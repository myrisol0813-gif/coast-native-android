import com.android.apksig.ApkVerifier;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.List;

/** Compiled and run against the exact SDK apksigner.jar used by the CLI. */
public final class FormalApkSigner {
    private static byte[] der(X509Certificate c) throws Exception {
        if (c == null) throw new FormalCertificatePolicy.Rejected("certificate_missing", "");
        return c.getEncoded();
    }
    private static List<byte[]> ders(List<X509Certificate> certs) throws Exception {
        List<byte[]> out = new ArrayList<>();
        for (X509Certificate c : certs) out.add(der(c));
        return out;
    }
    public static void main(String[] args) {
        try {
            if (args.length != 2) throw new FormalCertificatePolicy.Rejected("argument_contract", "");
            String expected = FormalCertificatePolicy.certificateDigest(Files.readAllBytes(Path.of(args[1])));
            ApkVerifier.Result r = new ApkVerifier.Builder(new File(args[0])).build().verify();
            if (!r.isVerified()) throw new FormalCertificatePolicy.Rejected("cryptographic_verification", "");
            List<byte[]> v1 = new ArrayList<>(), v2 = new ArrayList<>(), v3 = new ArrayList<>(), v31 = new ArrayList<>();
            for (var s : r.getV1SchemeSigners()) v1.add(der(s.getCertificate()));
            for (var s : r.getV2SchemeSigners()) v2.add(der(s.getCertificate()));
            for (var s : r.getV3SchemeSigners()) v3.add(der(s.getCertificate()));
            for (var s : r.getV31SchemeSigners()) v31.add(der(s.getCertificate()));
            var lineage = r.getSigningCertificateLineage();
            // v4 detached signature is not part of this APK verification. Do not supply an idsig.
            FormalCertificatePolicy.verify(true, ders(r.getSignerCertificates()),
                List.of(v1,v2,v3,v31), lineage == null ? List.of() : ders(lineage.getCertificatesInLineage()),
                expected);
            System.out.println("FORMAL_SIGNATURE_OK signerCount=1 completeDerDigestMatch=true");
        } catch (FormalCertificatePolicy.Rejected e) {
            System.out.println("FORMAL_SIGNATURE_REJECT reason=" + e.reason);
            System.exit(1);
        } catch (Exception e) {
            // No stack trace, certificate subject, paths, archive bytes or input values.
            System.out.println("FORMAL_SIGNATURE_REJECT reason=verifier_exception");
            System.exit(1);
        }
    }
}
