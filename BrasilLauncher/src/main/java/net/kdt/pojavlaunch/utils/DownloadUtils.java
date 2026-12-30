package net.kdt.pojavlaunch.utils;

import androidx.annotation.Nullable;

import com.matheustgp.brasillauncher.R;
import com.matheustgp.brasillauncher.utils.Logging;
import com.matheustgp.brasillauncher.utils.AppStrings;
import com.matheustgp.brasillauncher.utils.path.PathManager;
import com.matheustgp.brasillauncher.utils.ZHTools;
import com.matheustgp.brasillauncher.utils.path.UrlManager;

import net.kdt.pojavlaunch.Tools;

import org.apache.commons.io.IOUtils;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Callable;

import javax.net.ssl.SSLException;

/**
 * Downloads com tolerância a falhas de rede:
 * <ul>
 *   <li>timeouts de conexão e de leitura (nada fica travado para sempre);</li>
 *   <li>o status HTTP é conferido (uma página de erro nunca é gravada como se fosse o arquivo);</li>
 *   <li>falhas passageiras (queda de conexão, timeout, HTTP 5xx/429) são repetidas com espera crescente;</li>
 *   <li>arquivos são gravados em um {@code .part} e só viram o arquivo final quando completos, e uma queda no meio
 *       retoma de onde parou (cabeçalho {@code Range}) em vez de recomeçar;</li>
 *   <li>o erro final vem com uma mensagem clara em português (sem internet, servidor fora do ar, sem espaço...).</li>
 * </ul>
 */
@SuppressWarnings("IOStreamConstructor")
public class DownloadUtils {
    private static final String TAG = "DownloadUtils";

    /** Tentativas por download (a primeira mais as repetições). */
    public static final int DEFAULT_ATTEMPTS = 4;
    private static final int CONNECT_TIMEOUT_MS = 15_000;
    private static final int READ_TIMEOUT_MS = 20_000;
    /** Espera antes da 2ª, 3ª, 4ª... tentativa (a última se repete). */
    private static final long[] BACKOFF_MS = {1_000, 3_000, 6_000, 10_000};
    /**
     * Quando a conexão falha (sem DNS, sem rota, timeout, conexão cortada), as tentativas não se esgotam logo: o download espera
     * até este tempo pela volta da conexão (troca de Wi-Fi, túnel, sinal fraco) antes de desistir.
     */
    private static final long NETWORK_GRACE_MS = 120_000;

    // ---------- Erros ----------

    /** Resposta HTTP que não é de sucesso. */
    public static class HttpStatusException extends IOException {
        public final int code;

        public HttpStatusException(int code, String message) {
            super(message);
            this.code = code;
        }
    }

    /** Falha ao gravar no armazenamento do aparelho: repetir o download não adianta. */
    private static class LocalFileException extends IOException {
        LocalFileException(IOException cause) {
            super(cause.getMessage(), cause);
        }
    }

    public static class SHA1VerificationException extends IOException {
        public SHA1VerificationException(String message) {
            super(message);
        }
    }

    public interface ParseCallback<T> {
        T process(String input) throws ParseException;
    }

    public static class ParseException extends Exception {
        public ParseException(Exception e) {
            super(e);
        }
    }

    private static boolean isRetryable(IOException e) {
        if (e instanceof LocalFileException || e instanceof FileNotFoundException) return false;
        if (e instanceof HttpStatusException) {
            int code = ((HttpStatusException) e).code;
            return code == 408 || code == 429 || code >= 500;
        }
        // SocketTimeoutException é uma InterruptedIOException, mas só as "de verdade" (cancelamento) param
        if (e instanceof InterruptedIOException && !(e instanceof SocketTimeoutException)) return false;
        return true;
    }

    /**
     * A falha é da conexão (e não uma resposta do servidor): sem rede, tempo esgotado ou conexão cortada no meio.
     * O corte ("unexpected end of stream", "Connection reset", queda durante o SSL, arquivo pela metade) é comum em rede
     * móvel com vários downloads juntos; ele parava a instalação inteira depois de 4 tentativas (uns 10 segundos).
     */
    private static boolean isConnectionTrouble(IOException e) {
        if (e instanceof HttpStatusException) return false;
        for (Throwable t = e; t != null; t = t.getCause()) {
            // Certificado recusado (data errada, rede com login) não se resolve esperando
            if (t instanceof java.security.cert.CertificateException
                    || t instanceof javax.net.ssl.SSLPeerUnverifiedException) return false;
        }
        return true;
    }

    /** O servidor ou a rede fechou a conexão no meio da resposta. */
    private static boolean isConnectionDropped(IOException e) {
        if (e instanceof java.net.SocketException) return true;
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof java.io.EOFException) return true;
            String message = t.getMessage();
            if (message != null && message.contains("unexpected end of stream")) return true;
        }
        return false;
    }

    /**
     * Decide se vale tentar de novo depois da falha [e] na tentativa de número [attempt] (a partir de 0).
     * Além do limite normal de tentativas, concede a espera pela volta da rede (só quando há mais de 2 tentativas
     * configuradas, para o espelho continuar caindo rápido para a fonte oficial).
     * @param graceDeadline instante-limite da espera por rede, em um array de 1 posição (0 = ainda não começou)
     */
    private static boolean shouldRetry(IOException e, int attempt, int maxAttempts, long[] graceDeadline) {
        if (attempt + 1 < maxAttempts) return true;
        if (maxAttempts <= 2 || !isConnectionTrouble(e)) return false;
        long now = System.currentTimeMillis();
        if (graceDeadline[0] == 0) graceDeadline[0] = now + NETWORK_GRACE_MS;
        return now < graceDeadline[0];
    }

    private static String hostOf(String url) {
        try {
            return new URL(url).getHost();
        } catch (Exception e) {
            return url;
        }
    }

    /** Converte a falha técnica em um erro com mensagem clara. A causa original continua anexada. */
    private static IOException describe(String url, IOException e) {
        if (e instanceof LocalFileException) {
            return new IOException(AppStrings.get(R.string.bl_dl_local_file_error, e.getMessage()),
                    e.getCause() != null ? e.getCause() : e);
        }
        String host = hostOf(url);
        String message;
        IOException result;
        if (e instanceof HttpStatusException) {
            int code = ((HttpStatusException) e).code;
            message = code == 404 || code == 410
                    ? AppStrings.get(R.string.bl_dl_not_found, host, code)
                    : AppStrings.get(R.string.bl_dl_http_error, host, code);
            result = code == 404 || code == 410 ? new FileNotFoundException(message + "\n" + url) : new IOException(message + "\n" + url);
        } else {
            if (e instanceof UnknownHostException) {
                message = AppStrings.get(R.string.bl_dl_no_internet, host);
            } else if (e instanceof SocketTimeoutException) {
                message = AppStrings.get(R.string.bl_dl_timeout, host);
            } else if (e instanceof ConnectException) {
                message = AppStrings.get(R.string.bl_dl_connect_failed, host);
            } else if (e instanceof SSLException) {
                message = AppStrings.get(R.string.bl_dl_ssl, host);
            } else if (e instanceof InterruptedIOException) {
                message = AppStrings.get(R.string.bl_dl_cancelled);
            } else if (e instanceof FileNotFoundException) {
                message = AppStrings.get(R.string.bl_dl_not_found_host, host);
            } else if (isConnectionDropped(e)) {
                message = AppStrings.get(R.string.bl_dl_dropped, host);
            } else {
                message = AppStrings.get(R.string.bl_dl_network_fail, host, e.getMessage());
            }
            result = e instanceof FileNotFoundException ? new FileNotFoundException(message + "\n" + url) : new IOException(message + "\n" + url);
        }
        result.initCause(e);
        return result;
    }

    private static void backoff(int attempt) throws IOException {
        long wait = BACKOFF_MS[Math.min(attempt - 1, BACKOFF_MS.length - 1)];
        // Um pouco de variação evita que todas as threads tentem de novo no mesmo instante
        wait += (long) (Math.random() * 500);
        try {
            Thread.sleep(wait);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException(AppStrings.get(R.string.bl_dl_cancelled));
        }
    }

    private static HttpURLConnection open(String url, long rangeStart) throws IOException {
        HttpURLConnection conn = UrlManager.createHttpConnection(new URL(url));
        conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
        conn.setReadTimeout(READ_TIMEOUT_MS);
        // Sem compressão: o Content-Length passa a ser o tamanho real do arquivo e o Range funciona
        conn.setRequestProperty("Accept-Encoding", "identity");
        if (rangeStart > 0) conn.setRequestProperty("Range", "bytes=" + rangeStart + "-");
        return conn;
    }

    // ---------- Texto e bytes ----------

    /** Baixa para a memória, com repetição em falhas passageiras. */
    public static byte[] downloadBytes(String url) throws IOException {
        IOException last = null;
        long[] grace = new long[1];
        for (int attempt = 0; ; attempt++) {
            if (attempt > 0) backoff(attempt);
            HttpURLConnection conn = null;
            try {
                conn = open(url, 0);
                conn.setDoInput(true);
                int code = conn.getResponseCode();
                if (code != HttpURLConnection.HTTP_OK) {
                    throw new HttpStatusException(code, "Server returned HTTP " + code + ": " + conn.getResponseMessage());
                }
                long expected = conn.getContentLengthLong();
                byte[] data;
                try (InputStream is = conn.getInputStream()) {
                    data = IOUtils.toByteArray(is);
                }
                if (expected >= 0 && data.length != expected) {
                    throw new IOException(AppStrings.get(R.string.bl_dl_incomplete, data.length, expected));
                }
                return data;
            } catch (IOException e) {
                last = e;
                if (!isRetryable(e) || !shouldRetry(e, attempt, DEFAULT_ATTEMPTS, grace)) throw describe(url, e);
                Logging.w(TAG, "Attempt " + (attempt + 1) + " failed for " + url + ": " + e);
            } finally {
                if (conn != null) conn.disconnect();
            }
        }
    }

    public static void download(String url, OutputStream os) throws IOException {
        os.write(downloadBytes(url));
    }

    public static void download(URL url, OutputStream os) throws IOException {
        download(url.toString(), os);
    }

    public static String downloadString(String url) throws IOException {
        return new String(downloadBytes(url), StandardCharsets.UTF_8);
    }

    // ---------- Arquivos ----------

    public static void downloadFile(String url, File out) throws IOException {
        downloadFileMonitored(url, out, null, (curr, max) -> {});
    }

    public static void downloadFileMonitored(String urlInput, File outputFile, @Nullable byte[] buffer,
                                             Tools.DownloaderFeedback monitor) throws IOException {
        downloadFileMonitored(urlInput, outputFile, buffer, monitor, DEFAULT_ATTEMPTS);
    }

    /**
     * Baixa [urlInput] para [outputFile]. O arquivo só aparece no destino quando está completo; uma queda no meio é
     * retomada de onde parou, até [maxAttempts] tentativas.
     */
    public static void downloadFileMonitored(String urlInput, File outputFile, @Nullable byte[] buffer,
                                             Tools.DownloaderFeedback monitor, int maxAttempts) throws IOException {
        FileUtils.ensureParentDirectory(outputFile);
        // O nome do parcial inclui o endereço: um parcial de outra versão do mesmo arquivo nunca é retomado por engano
        File part = new File(outputFile.getPath() + "." + Integer.toHexString(urlInput.hashCode()) + ".part");
        if (buffer == null) buffer = new byte[65535];

        final int attempts = Math.max(1, maxAttempts);
        long[] grace = new long[1];
        for (int attempt = 0; ; attempt++) {
            if (attempt > 0) backoff(attempt);
            try {
                fetchOnce(urlInput, outputFile, part, buffer, monitor);
                return;
            } catch (IOException e) {
                if (!isRetryable(e)) {
                    part.delete();
                    throw describe(urlInput, e);
                }
                if (!shouldRetry(e, attempt, attempts, grace)) {
                    // O parcial fica para a próxima vez retomar dele
                    throw describe(urlInput, e);
                }
                Logging.w(TAG, "Attempt " + (attempt + 1) + " failed for " + urlInput + ": " + e);
            }
        }
    }

    private static void fetchOnce(String url, File target, File part, byte[] buffer,
                                  Tools.DownloaderFeedback monitor) throws IOException {
        long offset = part.isFile() ? part.length() : 0;
        HttpURLConnection conn = open(url, offset);
        try {
            int code = conn.getResponseCode();
            boolean append;
            long total;
            if (code == HttpURLConnection.HTTP_PARTIAL) {
                append = offset > 0;
                total = totalFromContentRange(conn.getHeaderField("Content-Range"));
                if (total < 0 && conn.getContentLengthLong() >= 0) total = offset + conn.getContentLengthLong();
            } else if (code == HttpURLConnection.HTTP_OK) {
                // O servidor ignorou o Range (ou não havia parcial): recomeça do zero
                append = false;
                offset = 0;
                total = conn.getContentLengthLong();
            } else if (code == 416 && offset > 0) {
                // O parcial não serve mais (ex.: o arquivo mudou): descarta e tenta de novo do começo
                part.delete();
                throw new IOException("Parcial inválido, recomeçando");
            } else {
                throw new HttpStatusException(code, "Server returned HTTP " + code + ": " + conn.getResponseMessage());
            }

            OutputStream out;
            try {
                out = new FileOutputStream(part, append);
            } catch (IOException e) {
                throw new LocalFileException(e);
            }
            try (InputStream in = conn.getInputStream(); OutputStream fos = out) {
                long overall = offset;
                int read;
                while ((read = in.read(buffer)) != -1) {
                    try {
                        fos.write(buffer, 0, read);
                    } catch (IOException e) {
                        throw new LocalFileException(e);
                    }
                    overall += read;
                    if (monitor != null) monitor.updateProgress(overall, total);
                    if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException(AppStrings.get(R.string.bl_dl_cancelled));
                }
            }

            if (total >= 0 && part.length() != total) {
                throw new IOException(AppStrings.get(R.string.bl_dl_incomplete, part.length(), total));
            }
            if (target.exists() && !target.delete()) {
                throw new LocalFileException(new IOException(AppStrings.get(R.string.bl_dl_cannot_replace, target.getName())));
            }
            if (!part.renameTo(target)) {
                throw new LocalFileException(new IOException(AppStrings.get(R.string.bl_dl_cannot_save, target.getName())));
            }
        } finally {
            conn.disconnect();
        }
    }

    /** Tamanho total em `Content-Range: bytes 100-999/1000`; -1 se não vier (ou for `*`). */
    private static long totalFromContentRange(@Nullable String header) {
        if (header == null) return -1;
        int slash = header.lastIndexOf('/');
        if (slash < 0) return -1;
        try {
            return Long.parseLong(header.substring(slash + 1).trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    // ---------- Texto com cache ----------

    public static <T> T downloadStringCached(String url, String cacheName, boolean force, ParseCallback<T> parseCallback) throws IOException, ParseException {
        File cacheDestination = new File(PathManager.DIR_CACHE_STRING, cacheName);
        if (force && cacheDestination.exists()) org.apache.commons.io.FileUtils.deleteQuietly(cacheDestination);
        if (cacheDestination.isFile() && cacheDestination.canRead() &&
                ZHTools.getCurrentTimeMillis() < (cacheDestination.lastModified() + 86400000)) {
            try {
                String cachedString = Tools.read(new FileInputStream(cacheDestination));
                return parseCallback.process(cachedString);
            } catch (IOException e) {
                Logging.i(TAG, "Failed to read the cached file", e);
            } catch (ParseException e) {
                Logging.i(TAG, "Failed to parse the cached file", e);
            }
        }
        String urlContent;
        try {
            urlContent = DownloadUtils.downloadString(url);
        } catch (IOException e) {
            // Sem rede: um cache vencido ainda é melhor que nenhuma lista (só se o usuário não pediu para atualizar)
            if (!force && cacheDestination.isFile() && cacheDestination.canRead()) {
                try {
                    String stale = Tools.read(new FileInputStream(cacheDestination));
                    T result = parseCallback.process(stale);
                    Logging.w(TAG, "Using stale cache for " + url + " because the download failed: " + e.getMessage());
                    return result;
                } catch (Exception ignored) {
                    // cache ilegível: mostra o erro de rede
                }
            }
            throw e;
        }
        // if we download the file and fail parsing it, we will yeet outta there
        // and not cache the unparseable sting. We will return this after trying to save the downloaded
        // string into cache
        T parseResult = parseCallback.process(urlContent);

        boolean tryWriteCache;
        if (cacheDestination.exists()) {
            tryWriteCache = cacheDestination.canWrite();
        } else {
            tryWriteCache = FileUtils.ensureParentDirectorySilently(cacheDestination);
        }

        if (tryWriteCache) try {
            Tools.write(cacheDestination.getAbsolutePath(), urlContent);
        } catch (IOException e) {
            Logging.i(TAG, "Failed to cache the string", e);
        }
        return parseResult;
    }

    // ---------- Verificação de hash ----------

    private static <T> T downloadFile(Callable<T> downloadFunction) throws IOException {
        try {
            return downloadFunction.call();
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static boolean verifyFile(File file, String sha1) {
        return file.exists() && Tools.compareSHA1(file, sha1);
    }

    public static <T> T ensureSha1(File outputFile, @Nullable String sha1, Callable<T> downloadFunction) throws IOException {
        // Skip if needed
        if (sha1 == null) {
            // If the file exists and we don't know it's SHA1, don't try to redownload it.
            // (Os downloads são atômicos: um arquivo no destino é um arquivo completo.)
            if (outputFile.exists()) return null;
            else return downloadFile(downloadFunction);
        }

        int attempts = 0;
        boolean fileOkay = verifyFile(outputFile, sha1);
        T result = null;
        // Cada tentativa já repete a rede por conta própria; aqui só se refaz o que chegou com o conteúdo errado
        while (attempts < 3 && !fileOkay) {
            attempts++;
            if (outputFile.exists()) outputFile.delete();
            downloadFile(downloadFunction);
            fileOkay = verifyFile(outputFile, sha1);
        }
        if (!fileOkay) {
            outputFile.delete();
            throw new SHA1VerificationException(AppStrings.get(R.string.bl_dl_corrupted, outputFile.getName(), attempts));
        }
        return result;
    }

    // ---------- Tamanho ----------

    /**
     * Get the content length for a given URL.
     * @param url the URL to get the length for
     * @return the length in bytes or -1 if not available
     * @throws IOException if an I/O error occurs.
     */
    public static long getContentLength(String url) throws IOException {
        HttpURLConnection urlConnection = open(url, 0);
        try {
            urlConnection.setRequestMethod("HEAD");
            urlConnection.setDoInput(false);
            urlConnection.setDoOutput(false);
            urlConnection.connect();
            int responseCode = urlConnection.getResponseCode();
            if (responseCode >= 200 && responseCode <= 299) return urlConnection.getContentLengthLong();
            return -1;
        } finally {
            urlConnection.disconnect();
        }
    }
}
