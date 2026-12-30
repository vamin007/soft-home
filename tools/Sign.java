import com.android.apksig.ApkSigner;
import java.io.File;
import java.io.FileInputStream;
import java.nio.file.Files;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.X509Certificate;
import java.util.Collections;

/** Sign <key store> <password file> <in.apk> <out.apk> */
final class Sign {
    public static void main(String[] a) throws Exception {
        char[] pass = new String(Files.readAllBytes(new File(a[1]).toPath())).trim().toCharArray();
        KeyStore k = KeyStore.getInstance("PKCS12");
        try (FileInputStream in = new FileInputStream(a[0])) {
            k.load(in, pass);
        }
        ApkSigner.SignerConfig me = new ApkSigner.SignerConfig.Builder("SOFTHOME", (PrivateKey) k.getKey("softhome", pass),
                Collections.singletonList((X509Certificate) k.getCertificate("softhome"))).build();
        // Android 5.1 only knows the first kind of signature
        new ApkSigner.Builder(Collections.singletonList(me)).setInputApk(new File(a[2])).setOutputApk(new File(a[3]))
                .setV1SigningEnabled(true).setV2SigningEnabled(true).setV3SigningEnabled(false).build().sign();
    }
}
