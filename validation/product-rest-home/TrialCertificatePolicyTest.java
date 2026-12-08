import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

/** Real independent X.509 fixtures; no mock APK verification presented as real. */
public final class TrialCertificatePolicyTest {
    private static int cases;
    interface Check { void run() throws Exception; }
    static void reject(String reason, Check c) throws Exception {
        try { c.run(); } catch (TrialCertificatePolicy.Rejected e) {
            if (!reason.equals(e.reason)) throw new AssertionError("expected " + reason + " got " + e.reason);
            cases++; return;
        }
        throw new AssertionError("accepted " + reason);
    }
    public static void main(String[] args) throws Exception {
        byte[] good = Files.readAllBytes(Path.of(args[0]));
        byte[] bad = Files.readAllBytes(Path.of(args[1]));
        String expected = TrialCertificatePolicy.certificateDigest(good);
        if (expected.equals(TrialCertificatePolicy.certificateDigest(bad))) throw new AssertionError("fixture identities identical");
        var signers = List.of(good);
        var schemes = List.of(List.of(good),List.of(good),List.<byte[]>of());
        if (!expected.equals(TrialCertificatePolicy.verify(true,signers,schemes,List.of(),expected))) throw new AssertionError();
        cases++;
        reject("digest_mismatch", () -> TrialCertificatePolicy.verify(true,List.of(bad),List.of(List.of(bad)),List.of(),expected));
        reject("signer_count", () -> TrialCertificatePolicy.verify(true,List.of(good,bad),schemes,List.of(),expected));
        reject("signer_count", () -> TrialCertificatePolicy.verify(true,List.of(),schemes,List.of(),expected));
        reject("certificate_encoding", () -> TrialCertificatePolicy.verify(true,List.of(Arrays.copyOf(good,good.length-1)),schemes,List.of(),expected));
        reject("certificate_encoding", () -> TrialCertificatePolicy.verify(true,List.of(Arrays.copyOf(good,good.length+1)),schemes,List.of(),expected));
        reject("cryptographic_verification", () -> TrialCertificatePolicy.verify(false,signers,schemes,List.of(),expected));
        reject("scheme_signer_count", () -> TrialCertificatePolicy.verify(true,signers,List.of(List.of(good,bad)),List.of(),expected));
        reject("scheme_identity_mismatch", () -> TrialCertificatePolicy.verify(true,signers,List.of(List.of(bad)),List.of(),expected));
        reject("scheme_evidence_missing", () -> TrialCertificatePolicy.verify(true,signers,List.of(),List.of(),expected));
        reject("signing_lineage", () -> TrialCertificatePolicy.verify(true,signers,schemes,List.of(bad,good),expected));
        reject("expected_digest", () -> TrialCertificatePolicy.verify(true,signers,schemes,List.of(),expected.substring(1)));
        System.out.println("OFFLINE_TRIAL_CERT_POLICY_TEST_OK cases="+cases);
    }
}
