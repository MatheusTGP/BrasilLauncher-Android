package net.kdt.pojavlaunch.value;

import androidx.annotation.Keep;
import androidx.annotation.NonNull;

import com.google.gson.JsonSyntaxException;
import com.matheustgp.brasillauncher.feature.accounts.AccountsManager;
import com.matheustgp.brasillauncher.utils.Logging;
import com.matheustgp.brasillauncher.utils.path.PathManager;
import com.matheustgp.brasillauncher.skins.SkinFileDownloader;
import com.matheustgp.brasillauncher.utils.stringutils.StringUtilsKt;

import net.kdt.pojavlaunch.Tools;

import org.apache.commons.io.FileUtils;

import java.io.File;
import java.io.IOException;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

// Conta do Minecraft
@Keep
public class MinecraftAccount {
    public String accessToken = "0"; // access token
    public String clientToken = "0"; // clientID: refresh and invalidate
    public String profileId = "00000000-0000-0000-0000-000000000000"; // profile UUID, for obtaining skin
    public String username = "Steve";
    public String msaRefreshToken = "0";
    public String xuid;
    public String otherBaseUrl;
    public String otherAccount;
    public String otherPassword;
    public String accountType;
    /** Quando o accessToken da Microsoft expira (epoch em ms); 0 = desconhecido (aí lê o campo "exp" do próprio token). */
    public long accessTokenExpiresAt = 0;
    /** Login automático ao jogar (só contas Microsoft). null = ligado, para contas salvas antes desta opção existir. */
    public Boolean autoLogin = null;
    private final String uniqueUUID = UUID.randomUUID().toString().toLowerCase(Locale.ROOT);

    public void updateMicrosoftSkin() {
        updateSkin("https://sessionserver.mojang.com");
    }

    public void updateOtherSkin() {
        updateSkin(StringUtilsKt.removeSuffix(otherBaseUrl, "/") + "/sessionserver/");
    }

    private void updateSkin(String url) {
        File skinFile = new File(PathManager.DIR_USER_SKIN, uniqueUUID + ".png");
        if (skinFile.exists()) FileUtils.deleteQuietly(skinFile);
        try {
            new SkinFileDownloader().yggdrasil(url, skinFile, profileId);
            Logging.i("SkinLoader", "Update skin success");
        } catch (Exception e) {
            Logging.i("SkinLoader", "Could not update skin\n" + Tools.printToString(e));
        }
    }

    public void save() throws IOException {
        // Grava num arquivo temporário e troca de uma vez: se o app fechar no meio da gravação, a conta antiga continua
        // inteira. Antes o arquivo era truncado primeiro e podia ficar vazio, e uma conta vazia derrubava o launcher.
        File target = new File(PathManager.DIR_ACCOUNT_NEW, uniqueUUID);
        File temp = new File(PathManager.DIR_ACCOUNT_NEW, "." + uniqueUUID + ".tmp");
        Tools.write(temp.getAbsolutePath(), Tools.GLOBAL_GSON.toJson(this));
        if (!temp.renameTo(target)) {
            FileUtils.deleteQuietly(temp);
            Tools.write(target.getAbsolutePath(), Tools.GLOBAL_GSON.toJson(this));
        }
    }
    
    public static MinecraftAccount parseFromJson(String content) throws JsonSyntaxException {
        return Tools.GLOBAL_GSON.fromJson(content, MinecraftAccount.class);
    }

    public static MinecraftAccount loadFromProfileID(String profileID) {
        for (MinecraftAccount account : AccountsManager.INSTANCE.getAllAccounts()) {
            if (Objects.equals(account.profileId, profileID)) return account;
        }
        return null;
    }

    public static MinecraftAccount loadFromUniqueUUID(String uniqueUUID) {
        if(!accountExists(uniqueUUID)) return null;
        try {
            MinecraftAccount acc = parseFromJson(Tools.read(PathManager.DIR_ACCOUNT_NEW + "/" + uniqueUUID));
            // Arquivo vazio (gravação interrompida) vira null no Gson: tratar como conta inexistente em vez de NullPointerException
            if (acc == null) {
                Logging.w(MinecraftAccount.class.getName(), "Empty account file: " + uniqueUUID);
                return null;
            }
            if (acc.accessToken == null) {
                acc.accessToken = "0";
            }
            if (acc.clientToken == null) {
                acc.clientToken = "0";
            }
            if (acc.profileId == null) {
                acc.profileId = "00000000-0000-0000-0000-000000000000";
            }
            if (acc.username == null) {
                acc.username = "0";
            }
            if (acc.msaRefreshToken == null) {
                acc.msaRefreshToken = "0";
            }
            return acc;
        } catch(IOException | RuntimeException e) {
            // RuntimeException cobre o JsonSyntaxException e qualquer outro erro de formato do JSON
            Logging.e(MinecraftAccount.class.getName(), "Caught an exception while loading the profile",e);
            return null;
        }
    }

    private static boolean accountExists(String uniqueUUID) {
        return uniqueUUID != null && !uniqueUUID.isEmpty() && new File(PathManager.DIR_ACCOUNT_NEW + "/" + uniqueUUID).exists();
    }

    /** O launcher refaz o login da Microsoft quando o token expirar? (o padrão é sim) */
    public boolean isAutoLoginEnabled() {
        return autoLogin == null || autoLogin;
    }

    /** Momento (epoch em ms) em que o accessToken deixa de valer, ou 0 se não der para saber. */
    public long getAccessTokenExpiry() {
        if (accessTokenExpiresAt > 0) return accessTokenExpiresAt;
        // O token da Minecraft Services é um JWT: o campo "exp" (em segundos) vem dentro dele, sem precisar de rede
        try {
            String[] parts = accessToken.split("\\.");
            if (parts.length < 2) return 0;
            byte[] payload = android.util.Base64.decode(parts[1], android.util.Base64.URL_SAFE | android.util.Base64.NO_PADDING | android.util.Base64.NO_WRAP);
            long exp = new org.json.JSONObject(new String(payload, java.nio.charset.StandardCharsets.UTF_8)).optLong("exp", 0);
            return exp * 1000L;
        } catch (Exception e) {
            return 0;
        }
    }

    /** O accessToken ainda vale (com 5 minutos de folga, para não vencer no meio da partida)? Usa a data e hora do aparelho. */
    public boolean isAccessTokenValid() {
        long expiry = getAccessTokenExpiry();
        return expiry > 0 && System.currentTimeMillis() < expiry - 5 * 60 * 1000L;
    }

    public String getUniqueUUID() {
        return this.uniqueUUID;
    }

    @NonNull
    @Override
    public String toString() {
        return "MinecraftAccount{" +
                "username='" + username + '\'' +
                ", accountType=" + accountType +
                '}';
    }
}
