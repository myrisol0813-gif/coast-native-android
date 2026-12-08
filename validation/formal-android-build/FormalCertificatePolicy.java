import java.io.ByteArrayInputStream;
import java.security.MessageDigest;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;

/** No Android tool output parsing: policy consumes verified X.509 DER bytes. */
final class FormalCertificatePolicy {
    static final class Rejected extends Exception {
        final String reason;
        Rejected(String reason, String detail) {
            super(detail); this.reason = reason;
        }
    }
    private static Rejected reject(String reason, String detail) {
        return new Rejected(reason, detail);
    }
    static String digest(byte[] der) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(der));
    }
    static String certificateDigest(byte[] der) throws Rejected {
        try {
            if (der == null || der.length == 0) throw new Exception();
            ByteArrayInputStream input = new ByteArrayInputStream(der);
            X509Certificate cert = (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(input);
            if (input.available() != 0 || !Arrays.equals(der, cert.getEncoded())) throw new Exception();
            return digest(der);
        } catch (Exception e) {
            throw reject("certificate_encoding", "");
        }
    }
    static String verify(boolean verified, List<byte[]> signers, List<List<byte[]>> schemes,
                         List<byte[]> lineage, String expected) throws Rejected {
        if (expected == null || !expected.matches("[0-9a-f]{64}")) throw reject("expected_digest", "");
        if (!verified) throw reject("cryptographic_verification", "");
        if (signers.size() != 1) throw reject("signer_count", "count=" + signers.size());
        String actual = certificateDigest(signers.get(0));
        // Each applicable signature scheme must use the same single identity.
        // A top-level signer list alone can omit earlier SDK-targeted identities.
        boolean hasScheme = false;
        for (List<byte[]> scheme : schemes) {
            if (scheme.isEmpty()) continue;
            hasScheme = true;
            if (scheme.size() != 1) throw reject("scheme_signer_count", "count=" + scheme.size());
            if (!certificateDigest(scheme.get(0)).equals(actual)) throw reject("scheme_identity_mismatch", "");
        }
        if (!hasScheme) throw reject("scheme_evidence_missing", "");
        if (lineage.size() > 1) throw reject("signing_lineage", "count=" + lineage.size());
        if (lineage.size() == 1 && !certificateDigest(lineage.get(0)).equals(actual))
            throw reject("signing_lineage", "count=1");
        if (!actual.equals(expected))
            throw reject("digest_mismatch", "expected=" + expected + " actual=" + actual);
        return actual;
    }
}
