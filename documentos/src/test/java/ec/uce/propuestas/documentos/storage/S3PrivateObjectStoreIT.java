package ec.uce.propuestas.documentos.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.S3Exception;

/**
 * Opt-in check against any S3-compatible service. Needs S3_IT_ENDPOINT, S3_IT_BUCKET, S3_IT_ACCESS_KEY and
 * S3_IT_SECRET_KEY; skipped if any is missing. Writes new keys under exports/ and deletes nothing.
 */
class S3PrivateObjectStoreIT {
    private static final byte[] BYTES = "synthetic isolated document".getBytes(StandardCharsets.UTF_8);
    private static final String FINGERPRINT = "a".repeat(64);

    @Test
    void writesConditionallyAndRecoversOnlyConfirmedPrivateObject() throws Exception {
        String bucket = System.getenv("S3_IT_BUCKET");
        try (S3Client client = client()) {
            var storage = new S3PrivateObjectStore(client, bucket);
            String key = newKey();
            var uploaded = storage.store(key, BYTES, "application/pdf", "synthetic.pdf", FINGERPRINT);
            assertEquals(key, uploaded.key());
            assertEquals(BYTES.length, uploaded.size());
            assertEquals(sha256(BYTES), uploaded.checksumSha256());
            assertEquals(uploaded, storage.confirm(key, BYTES, "application/pdf", "synthetic.pdf", FINGERPRINT));

            byte[] changed = "changed".getBytes(StandardCharsets.UTF_8);
            var conflict = assertThrows(
                    IllegalStateException.class,
                    () -> storage.store(key, changed, "application/pdf", "synthetic.pdf", "b".repeat(64)));
            assertEquals(412, ((S3Exception) conflict.getCause()).statusCode());
            assertEquals(uploaded, storage.confirmExisting(key, "application/pdf", "synthetic.pdf", FINGERPRINT));
            assertEquals(
                    sha256(BYTES),
                    sha256(client.getObjectAsBytes(r -> r.bucket(bucket).key(key))
                            .asByteArray()));
        }
    }

    @Test
    void serviceRejectsBytesThatDoNotMatchTheDeclaredSha256() throws Exception {
        String bucket = System.getenv("S3_IT_BUCKET");
        try (S3Client client = client()) {
            String key = newKey();
            String wrong = sha256("other bytes".getBytes(StandardCharsets.UTF_8));
            var rejected = assertThrows(
                    S3Exception.class,
                    () -> client.putObject(
                            r -> r.bucket(bucket).key(key).checksumSHA256(wrong), RequestBody.fromBytes(BYTES)));
            assertEquals(400, rejected.statusCode());
            var missing = assertThrows(
                    S3Exception.class,
                    () -> new S3PrivateObjectStore(client, bucket)
                            .confirmExisting(key, "application/pdf", "synthetic.pdf", FINGERPRINT));
            assertEquals(404, missing.statusCode());
        }
    }

    private static S3Client client() {
        assumeTrue(
                Stream.of("S3_IT_ENDPOINT", "S3_IT_BUCKET", "S3_IT_ACCESS_KEY", "S3_IT_SECRET_KEY")
                        .map(System::getenv)
                        .allMatch(value -> value != null && !value.isBlank()),
                "S3_IT_* no definidas");
        return S3Client.builder()
                .endpointOverride(URI.create(System.getenv("S3_IT_ENDPOINT")))
                .region(Region.US_EAST_1)
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(
                        System.getenv("S3_IT_ACCESS_KEY"), System.getenv("S3_IT_SECRET_KEY"))))
                .forcePathStyle(true)
                .build();
    }

    private static String newKey() {
        UUID random = UUID.randomUUID();
        return "exports/"
                + new UUID((random.getMostSignificantBits() & ~0xf000L) | 0x7000L, random.getLeastSignificantBits());
    }

    private static String sha256(byte[] bytes) throws Exception {
        return Base64.getEncoder()
                .encodeToString(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
}
