package net.kdt.pojavlaunch.mirrors;

import androidx.annotation.Nullable;

import com.matheustgp.brasillauncher.utils.Logging;
import com.matheustgp.brasillauncher.setting.AllSettings;

import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.utils.DownloadUtils;

import java.io.File;
import java.io.IOException;
import java.net.ConnectException;
import java.net.MalformedURLException;
import java.net.NoRouteToHostException;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

public class DownloadMirror {
    public static final int DOWNLOAD_CLASS_LIBRARIES = 0;
    public static final int DOWNLOAD_CLASS_METADATA = 1;
    public static final int DOWNLOAD_CLASS_ASSETS = 2;

    /** Tentativas na primeira fonte antes de cair para a outra. */
    private static final int MIRROR_ATTEMPTS = 2;
    /** Por quanto tempo uma fonte que nao conectou fica por ultimo na fila (evita esperar o timeout a cada arquivo). */
    private static final long UNREACHABLE_TTL_MS = 300_000L;
    private static final ConcurrentHashMap<String, Long> sUnreachableSources = new ConcurrentHashMap<>();
    private static final String URL_PROTOCOL_TAIL = "://";
    private static final String[] MIRROR_BMCLAPI = {
            "https://bmclapi2.bangbang93.com/maven",
            "https://bmclapi2.bangbang93.com",
            "https://bmclapi2.bangbang93.com/assets"
    };

    /**
     * Download a file with the current mirror. If the file is missing on the mirror,
     * fall back to the official source.
     * @param downloadClass Class of the download. Can either be DOWNLOAD_CLASS_LIBRARIES,
     *                      DOWNLOAD_CLASS_METADATA or DOWNLOAD_CLASS_ASSETS
     * @param urlInput The original (Mojang) URL for the download
     * @param outputFile The output file for the download
     * @param buffer The shared buffer
     * @param monitor The download monitor.
     */
    public static void downloadFileMirrored(int downloadClass, String urlInput, File outputFile,
                                            @Nullable byte[] buffer, Tools.DownloaderFeedback monitor) throws IOException {
        if (!isMirrored()) {
            // Sem espelho: uma unica fonte, com todas as tentativas
            DownloadUtils.downloadFileMonitored(urlInput, outputFile, buffer, monitor);
            return;
        }
        String mirrorUrl = getMirrorMapping(downloadClass, urlInput);
        // Os assets da Mojang sao servidos por CDN no mundo todo: ficam na frente, e o espelho so entra se a oficial
        // falhar (mesma ordem do ZalithLauncher2). Bibliotecas e metadados seguem espelho primeiro.
        boolean officialFirst = downloadClass == DOWNLOAD_CLASS_ASSETS && !mirrorUrl.equals(urlInput);
        String first = officialFirst ? urlInput : mirrorUrl;
        String second = officialFirst ? mirrorUrl : urlInput;
        // Uma fonte que acabou de nao conectar vai para o fim da fila
        if (isUnreachable(first) && !isUnreachable(second)) {
            String swap = first;
            first = second;
            second = swap;
        }
        try {
            // Na primeira fonte, poucas tentativas: se estiver fora do ar, a outra e o caminho mais rapido
            DownloadUtils.downloadFileMonitored(first, outputFile, buffer, monitor, MIRROR_ATTEMPTS);
            return;
        }catch (Exception e) {
            markIfUnreachable(first, e);
            Logging.w("DownloadMirror", "Cannot download the file from " + originOf(first), e);
            Logging.i("DownloadMirror", "Falling back to the other source");
        }
        try {
            DownloadUtils.downloadFileMonitored(second, outputFile, buffer, monitor);
        } catch (IOException | RuntimeException e) {
            markIfUnreachable(second, e);
            throw e;
        }
    }

    /**
     * Download a file with the current mirror. If the file is missing on the mirror,
     * fall back to the official source.
     * @param downloadClass Class of the download. Can either be DOWNLOAD_CLASS_LIBRARIES,
     *                      DOWNLOAD_CLASS_METADATA or DOWNLOAD_CLASS_ASSETS
     * @param urlInput The original (Mojang) URL for the download
     * @param outputFile The output file for the download
     */
    public static void downloadFileMirrored(int downloadClass, String urlInput, File outputFile) throws IOException {
        downloadFileMirrored(downloadClass, urlInput, outputFile, null, (curr, max) -> {});
    }

    /**
     * Get the content length of a file on the current mirror. If the file is missing on the mirror,
     * or the mirror does not give out the length, request the length from the original source
     * @param downloadClass Class of the download. Can either be DOWNLOAD_CLASS_LIBRARIES,
     *                      DOWNLOAD_CLASS_METADATA or DOWNLOAD_CLASS_ASSETS
     * @param urlInput The original (Mojang) URL for the download
     * @return the length of the file denoted by the URL in bytes, or -1 if not available
     */
    public static long getContentLengthMirrored(int downloadClass, String urlInput) throws IOException {
        long length = DownloadUtils.getContentLength(getMirrorMapping(downloadClass, urlInput));
        if(length < 1) {
            Logging.w("DownloadMirror", "Unable to get content length from mirror");
            Logging.i("DownloadMirror", "Falling back to default source");
            return DownloadUtils.getContentLength(urlInput);
        }else {
            return length;
        }
    }

    /**
     * Download a file as a string from the current mirror. If the file does not exist on the mirror
     * or the mirror returns an invalid string, request the file from the original source
     * @param downloadClass Class of the download. Can either be DOWNLOAD_CLASS_LIBRARIES,
     *                      DOWNLOAD_CLASS_METADATA or DOWNLOAD_CLASS_ASSETS
     * @param urlInput The original (Mojang) URL for the download
     * @return the contents of the downloaded file as a String.
     */
    public static String downloadStringMirrored(int downloadClass, String urlInput) throws IOException{
        String resultString = null;
        if (isMirrored()) {
            try {
                resultString = DownloadUtils.downloadString(getMirrorMapping(downloadClass, urlInput));
            } catch (IOException e) {
                // Não achou (404) ou o espelho está fora do ar: segue para a fonte oficial
                Logging.w("DownloadMirror", "Failed to download string from mirror", e);
            }
        }
        if(Tools.isValidString(resultString)) {
            return resultString;
        }else {
            Logging.w("DownloadMirror", "Downloaded string is invalid, falling back to default");
        }
        return DownloadUtils.downloadString(urlInput);
    }

    private static String originOf(String url) {
        try {
            URL parsed = new URL(url);
            return parsed.getProtocol() + "://" + parsed.getHost() + ":" + parsed.getPort();
        } catch (Exception e) {
            return url;
        }
    }

    private static boolean isUnreachable(String url) {
        String origin = originOf(url);
        Long markedAt = sUnreachableSources.get(origin);
        if (markedAt == null) return false;
        if (System.currentTimeMillis() - markedAt > UNREACHABLE_TTL_MS) {
            sUnreachableSources.remove(origin);
            return false;
        }
        return true;
    }

    private static void markIfUnreachable(String url, Throwable error) {
        // Falha de conexao (nao conecta, nome nao resolve): tentar de novo na mesma fonte nao adianta por um tempo
        for (Throwable current = error; current != null; current = current.getCause() == current ? null : current.getCause()) {
            boolean connectFailure = current instanceof ConnectException
                    || current instanceof UnknownHostException
                    || current instanceof NoRouteToHostException
                    || (current instanceof SocketTimeoutException && current.getMessage() != null
                        && current.getMessage().toLowerCase(java.util.Locale.ROOT).contains("connect"));
            if (connectFailure) {
                sUnreachableSources.put(originOf(url), System.currentTimeMillis());
                return;
            }
        }
    }

    /**
     * Check if the current download source is a mirror and not an official source.
     * @return true if the source is a mirror, false otherwise
     */
    public static boolean isMirrored() {
        return !Objects.equals(AllSettings.getDownloadSource().getValue(), "default");
    }

    private static String[] getMirrorSettings() {
        switch (Objects.requireNonNull(AllSettings.getDownloadSource().getValue())) {
            case "bmclapi": return MIRROR_BMCLAPI;
            case "default":
            default:
                return null;
        }
    }

    private static String getMirrorMapping(int downloadClass, String mojangUrl) throws MalformedURLException{
        String[] mirrorSettings = getMirrorSettings();
        if(mirrorSettings == null) return mojangUrl;
        int urlTail = getBaseUrlTail(mojangUrl);
        String baseUrl = mojangUrl.substring(0, urlTail);
        String path = mojangUrl.substring(urlTail);
        switch(downloadClass) {
            case DOWNLOAD_CLASS_ASSETS:
            case DOWNLOAD_CLASS_METADATA:
                baseUrl = mirrorSettings[downloadClass];
                break;
            case DOWNLOAD_CLASS_LIBRARIES:
                if(!baseUrl.endsWith("libraries.minecraft.net")) break;
                baseUrl = mirrorSettings[downloadClass];
                break;
        }
        return baseUrl + path;
    }

    private static int getBaseUrlTail(String wholeUrl) throws MalformedURLException{
        int protocolNameEnd = wholeUrl.indexOf(URL_PROTOCOL_TAIL);
        if(protocolNameEnd == -1)
            throw new MalformedURLException("No protocol, or non path-based URL");
        protocolNameEnd += URL_PROTOCOL_TAIL.length();
        int hostnameEnd = wholeUrl.indexOf('/', protocolNameEnd);
        if(protocolNameEnd >= wholeUrl.length() || hostnameEnd == protocolNameEnd)
            throw new MalformedURLException("No hostname");
        if(hostnameEnd == -1) hostnameEnd = wholeUrl.length();
        return hostnameEnd;
    }
}
