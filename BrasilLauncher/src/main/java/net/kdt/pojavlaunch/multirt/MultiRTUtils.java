package net.kdt.pojavlaunch.multirt;

import static org.apache.commons.io.FileUtils.listFiles;

import android.system.Os;

import com.kdt.ProgressLayout;
import com.matheustgp.brasillauncher.R;
import com.matheustgp.brasillauncher.utils.Logging;
import com.matheustgp.brasillauncher.feature.unpack.Jre;
import com.matheustgp.brasillauncher.utils.path.PathManager;
import com.matheustgp.brasillauncher.utils.stringutils.SortStrings;

import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.utils.MathUtils;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream;
import org.apache.commons.io.FileUtils;
import org.apache.commons.io.IOUtils;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;

public class MultiRTUtils {
    private static final HashMap<String,Runtime> sCache = new HashMap<>();
    private static final File RUNTIME_FOLDER = new File(PathManager.DIR_MULTIRT_HOME);
    private static final String JAVA_VERSION_STR = "JAVA_VERSION=\"";
    private static final String OS_ARCH_STR = "OS_ARCH=\"";

    public static List<Runtime> getRuntimes() {
        if (!RUNTIME_FOLDER.exists() && !RUNTIME_FOLDER.mkdirs()) {
            throw new RuntimeException("Failed to create runtime directory");
        }

        ArrayList<Runtime> runtimes = new ArrayList<>();
        File[] files = RUNTIME_FOLDER.listFiles();
        if (files != null) {
            for (File file : files) {
                if (file.isFile()) continue;

                String fileName = file.getName();
                Runtime runtime = read(fileName);

                for (Jre jre : Jre.getEntries()) {
                    if (jre.getJreName().equals(fileName)) {
                        runtime.isProvidedByLauncher = true;
                        break;
                    }
                }

                runtimes.add(runtime);
            }
        } else {
            throw new RuntimeException("The runtime directory does not exist");
        }

        runtimes.sort((o1, o2) -> {
            String thisRuntime = o1.versionString != null ? o1.versionString : o1.name;
            String otherRuntime = o2.versionString != null ? o2.versionString : o2.name;
            return -SortStrings.compareClassVersions(thisRuntime, otherRuntime);
        });

        return runtimes;
    }

    public static String getExactJreName(int majorVersion) {
        List<Runtime> runtimes = getRuntimes();
        for(Runtime r : runtimes)
            if(r.javaVersion == majorVersion)return r.name;

        return null;
    }

    public static String getNearestJreName(int majorVersion) {
        List<Runtime> runtimes = getRuntimes();
        MathUtils.RankedValue<Runtime> nearestRankedRuntime = MathUtils.findNearestPositive(majorVersion, runtimes, (runtime)->runtime.javaVersion);
        if(nearestRankedRuntime == null) return null;
        Runtime nearestRuntime = nearestRankedRuntime.value;
        if(nearestRuntime == null) return null;
        return nearestRuntime.name;
    }

    /**
     * Executa ajustes após a instalação do runtime.
     *
     * Responsável por:
     * - Corrigir libfreetype.
     * - Copiar bibliotecas nativas necessárias.
     * - Preparar o runtime para execução.
     *
     * Chamado após a instalação.
     */
    public static void postPrepare(String name) throws IOException {
        File dest = new File(RUNTIME_FOLDER,"/" + name);
        if(!dest.exists()) return;
        Runtime runtime = read(name);
        String libFolder = "lib";
        if(new File(dest,libFolder + "/" + runtime.arch).exists()) libFolder = libFolder + "/" + runtime.arch;
        File ftIn = new File(dest, libFolder + "/libfreetype.so.6");
        File ftOut = new File(dest, libFolder + "/libfreetype.so");
        if (ftIn.exists() && (!ftOut.exists() || ftIn.length() != ftOut.length())) {
            if(!ftIn.renameTo(ftOut)) throw new IOException("Failed to rename freetype");
        }

        // Refresh libraries
        copyDummyNativeLib("libawt_xawt.so", dest, libFolder);
    }

    /**
     * Instala um runtime utilizando o sistema Binpack.
     *
     * O runtime é dividido em:
     *
     * - Arquivos universais
     * - Arquivos específicos da plataforma
     *
     * Após a instalação:
     * - Executa unpack200
     * - Salva a versão do binpack
     * - Atualiza cache
     */
    public static void installRuntimeNamedBinpack(InputStream universalFileInputStream, InputStream platformBinsInputStream, String name, String binpackVersion) throws IOException {
        File dest = new File(RUNTIME_FOLDER,"/"+name);
        if(dest.exists()) FileUtils.deleteDirectory(dest);
        installRuntimeNamedNoRemove(universalFileInputStream,dest);
        installRuntimeNamedNoRemove(platformBinsInputStream,dest);

        unpack200(PathManager.DIR_NATIVE_LIB,RUNTIME_FOLDER + "/" + name);

        File binpack_verfile = new File(RUNTIME_FOLDER,"/"+name+"/pojav_version");
        FileOutputStream fos = new FileOutputStream(binpack_verfile);
        fos.write(binpackVersion.getBytes());
        fos.close();

        ProgressLayout.clearProgress(ProgressLayout.UNPACK_RUNTIME);

        forceReread(name);
    }


    public static String readInternalRuntimeVersion(String name) {
        File versionFile = new File(RUNTIME_FOLDER,"/" + name + "/pojav_version");
        try {
            if (versionFile.exists()) {
                return Tools.read(versionFile.getAbsolutePath());
            }else{
                return null;
            }
        }catch (IOException e) {
            Logging.e("ReadInternalRuntimeVersion", Tools.printToString(e));
            return null;
        }
    }

    /**
     * Remove completamente um runtime instalado.
     *
     * Exemplo:
     * removeRuntimeNamed("internal-17")
     *
     * Remove:
     * runtimes/internal-17
     */
    public static void removeRuntimeNamed(String name) throws IOException {
        File dest = new File(RUNTIME_FOLDER, name);
        if(dest.exists()) {
            FileUtils.deleteDirectory(dest);
            sCache.remove(name);
        }
    }

    /**
     * Retorna a pasta raiz de um runtime.
     *
     * Também verifica se o runtime é válido.
     *
     * Exemplo:
     * runtimes/internal-21
     *
     * Lança exceção caso o runtime esteja corrompido.
     */
    public static File getRuntimeHome(String name) {
        File dest = new File(RUNTIME_FOLDER, name);
        Logging.i("MiltiRTUitls", "Dest exists? "+dest.exists());
        if((!dest.exists()) || MultiRTUtils.forceReread(name).versionString == null) throw new RuntimeException("Selected runtime is broken!");
        return dest;
    }

    /**
     * Limpa o cache de um runtime e força nova leitura.
     *
     * Utilizado quando:
     * - Arquivos foram modificados.
     * - Runtime acabou de ser instalado.
     */
    public static Runtime forceReread(String name) {
        sCache.remove(name);
        return read(name);
    }

    /**
     * Lê informações de um runtime.
     *
     * Procura o arquivo:
     *
     * release
     *
     * Exemplo:
     * JAVA_VERSION="17.0.12"
     * OS_ARCH="aarch64"
     *
     * Extrai:
     * - Nome
     * - Versão Java
     * - Arquitetura
     *
     * Também mantém cache para evitar leituras repetidas.
     */
    public static Runtime read(String name) {
        Runtime returnRuntime = sCache.get(name);
        if(returnRuntime != null) return returnRuntime;
        File release = new File(RUNTIME_FOLDER,name+"/release");
        if(!release.exists()) {
            return new Runtime(name);
        }
        try {
            String content = Tools.read(release.getAbsolutePath());
            String javaVersion = Tools.extractUntilCharacter(content, JAVA_VERSION_STR, '"');
            String osArch = Tools.extractUntilCharacter(content, OS_ARCH_STR, '"');
            if(javaVersion != null && osArch != null) {
                // Versões como "17-ea", "21+35" ou "1.8.0_392": só os dígitos iniciais contam. Antes um sufixo
                // derrubava o launcher (NumberFormatException não era capturada) ao listar os Javas instalados.
                String[] javaVersionSplit = javaVersion.split("[.\\-+_]");
                String major = javaVersionSplit[0].equals("1") && javaVersionSplit.length > 1
                        ? javaVersionSplit[1] : javaVersionSplit[0];
                int javaVersionInt = 0;
                for (int i = 0; i < major.length() && Character.isDigit(major.charAt(i)); i++) {
                    javaVersionInt = javaVersionInt * 10 + (major.charAt(i) - '0');
                }
                returnRuntime = javaVersionInt > 0
                        ? new Runtime(name, javaVersion, osArch, javaVersionInt)
                        : new Runtime(name);
            }else{
                returnRuntime =  new Runtime(name);
            }
        }catch(IOException e) {
            returnRuntime =  new Runtime(name);
        }
        sCache.put(name, returnRuntime);
        return returnRuntime;
    }

    /**
     * Converte arquivos .pack para .jar.
     *
     * Necessário apenas para Java 8.
     *
     * Utiliza:
     * libunpack200.so
     *
     * Exemplo:
     * rt.jar.pack
     *
     * vira:
     * rt.jar
     *
     * Java 9+ não utiliza mais Pack200.
     */
    private static void unpack200(String nativeLibraryDir, String runtimePath) {

        File basePath = new File(runtimePath);
        Collection<File> files = listFiles(basePath, new String[]{"pack"}, true);

        File workdir = new File(nativeLibraryDir);

        ProcessBuilder processBuilder = new ProcessBuilder().directory(workdir);
        for(File jarFile : files){
            try{
                Process process = processBuilder.command("./libunpack200.so", "-r", jarFile.getAbsolutePath(), jarFile.getAbsolutePath().replace(".pack", "")).start();
                process.waitFor();
            }catch (InterruptedException | IOException e) {
                Logging.e("MULTIRT", "Failed to unpack the runtime !");
            }
        }
    }

    /**
     * Copia uma biblioteca nativa do launcher
     * para dentro do runtime.
     *
     * Exemplo:
     * libawt_xawt.so
     *
     * Usado para corrigir dependências ausentes
     * em alguns runtimes.
     */
    @SuppressWarnings("SameParameterValue")
    private static void copyDummyNativeLib(String name, File dest, String libFolder) throws IOException {
        File fileLib = new File(dest, "/"+libFolder + "/" + name);
        FileInputStream is = new FileInputStream(new File(PathManager.DIR_NATIVE_LIB, name));
        FileOutputStream os = new FileOutputStream(fileLib);
        IOUtils.copy(is, os);
        is.close();
        os.close();
    }

    /**
     * Instala um runtime sem apagar
     * a instalação existente.
     *
     * Utilizado pelo sistema Binpack,
     * onde múltiplos pacotes são extraídos
     * para o mesmo diretório.
     */
    private static void installRuntimeNamedNoRemove(InputStream runtimeInputStream, File dest) throws IOException {
        uncompressTarXZ(runtimeInputStream,dest);
        runtimeInputStream.close();
    }

    /**
     * Extrai um arquivo TAR.XZ para um diretório.
     *
     * Responsável por:
     * - Criar diretórios
     * - Extrair arquivos
     * - Restaurar links simbólicos
     * - Atualizar barra de progresso
     *
     * Exemplo:
     *
     * openjdk17.tar.xz
     *
     * ->
     *
     * runtimes/internal-17/
     */
    private static void uncompressTarXZ(final InputStream tarFileInputStream, final File dest) throws IOException {
        net.kdt.pojavlaunch.utils.FileUtils.ensureDirectory(dest);

        byte[] buffer = new byte[8192];
        TarArchiveInputStream tarIn = new TarArchiveInputStream(
                new XZCompressorInputStream(tarFileInputStream)
        );
        // Nomes do tar não são confiáveis (Java importado pelo usuário): a pasta de cada entrada, já resolvendo atalhos,
        // tem que ficar dentro de dest, e o alvo de um atalho também. Assim "../" e atalhos criados por entradas
        // anteriores não escrevem fora da pasta do Java (como no ZalithLauncher2, eee8f44cd).
        final File destCanonical = dest.getCanonicalFile();
        TarArchiveEntry tarEntry = tarIn.getNextTarEntry();
        // tarIn is a TarArchiveInputStream
        while (tarEntry != null) {

            final String tarEntryName = tarEntry.getName();
            ProgressLayout.setProgress(ProgressLayout.UNPACK_RUNTIME, 100, R.string.generic_unpacking, tarEntryName);

            File rawPath = new File(dest, tarEntryName).getAbsoluteFile();
            File parent = rawPath.getParentFile();
            File parentCanonical = parent != null ? parent.getCanonicalFile() : null;
            if (parentCanonical == null || !isInside(destCanonical, parentCanonical)) {
                Logging.w("MultiRT", "Skipped tar entry outside destination: " + tarEntryName);
                tarEntry = tarIn.getNextTarEntry();
                continue;
            }
            File destPath = new File(parentCanonical, rawPath.getName());
            net.kdt.pojavlaunch.utils.FileUtils.ensureParentDirectory(destPath);
            if (tarEntry.isSymbolicLink()) {
                File linkFile = new File(tarEntry.getLinkName());
                File linkTarget = linkFile.isAbsolute() ? linkFile.getCanonicalFile()
                        : new File(parentCanonical, tarEntry.getLinkName()).getCanonicalFile();
                if (!isInside(destCanonical, linkTarget)) {
                    Logging.w("MultiRT", "Skipped symbolic link outside destination: " + tarEntryName + " -> " + tarEntry.getLinkName());
                    tarEntry = tarIn.getNextTarEntry();
                    continue;
                }
                try {
                    // android.system.Os
                    // Libcore one support all Android versions
                    // Os.symlink(alvo, caminho_do_link): antes os dois argumentos estavam trocados (criava o link no lugar
                    // errado e dava ENOENT). Os JREs novos trazem links (ex.: legal/java.base/*.md), então agora o link é
                    // criado dentro da pasta do runtime, apontando para o alvo do tar; um link velho no mesmo lugar sai antes.
                    //noinspection ResultOfMethodCallIgnored
                    destPath.delete();
                    Os.symlink(tarEntry.getLinkName(), destPath.getAbsolutePath());
                } catch (Throwable e) {
                    Logging.e("MultiRT", Tools.printToString(e));
                }

            } else if (tarEntry.isDirectory()) {
                net.kdt.pojavlaunch.utils.FileUtils.ensureDirectory(destPath);
            } else if (!destPath.exists() || destPath.length() != tarEntry.getSize()) {
                FileOutputStream os = new FileOutputStream(destPath);
                IOUtils.copyLarge(tarIn, os, buffer);
                os.close();
            }
            tarEntry = tarIn.getNextTarEntry();
        }
        tarIn.close();
    }

    /** {@code file} é a própria pasta {@code root} ou está dentro dela (caminhos já canônicos). */
    private static boolean isInside(File root, File file) {
        String rootPath = root.getPath();
        String path = file.getPath();
        return path.equals(rootPath) || path.startsWith(rootPath + File.separator);
    }
}
