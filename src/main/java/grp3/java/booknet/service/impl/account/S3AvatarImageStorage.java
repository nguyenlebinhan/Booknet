package grp3.java.booknet.service.impl.account;

import grp3.java.booknet.service.account.AvatarImageStorage;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Production implementation of {@link AvatarImageStorage} backed by Amazon S3, so avatars
 * survive Fargate task replacement without an EFS mount (mirrors {@code S3CoverImageStorage}).
 */
@Service
@Profile("prod")
public class S3AvatarImageStorage implements AvatarImageStorage {

    private static final String KEY_PREFIX = "avatars/";
    private static final Pattern STORED_FILE_NAME =
            Pattern.compile("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}_\\d+$");

    private final S3Client s3Client;
    private final String bucket;

    public S3AvatarImageStorage(
            S3Client s3Client,
            @Value("${app.storage.s3-bucket:}") String bucket) {
        this.s3Client = s3Client;
        this.bucket = bucket;
    }

    @Override
    public String store(MultipartFile file, Long userId) throws IOException {
        String filename = UUID.randomUUID() + "_" + System.currentTimeMillis();
        s3Client.putObject(
                PutObjectRequest.builder().bucket(bucket).key(KEY_PREFIX + filename).build(),
                RequestBody.fromBytes(file.getBytes()));
        return "/avatars/" + filename;
    }

    @Override
    public Resource load(String fileName) throws IOException {
        if (fileName == null || !STORED_FILE_NAME.matcher(fileName).matches()) {
            throw new NoSuchFileException("Avatar image not found.");
        }
        try {
            byte[] bytes = s3Client.getObject(
                            GetObjectRequest.builder().bucket(bucket).key(KEY_PREFIX + fileName).build())
                    .readAllBytes();
            return new ByteArrayResource(bytes);
        } catch (NoSuchKeyException ex) {
            throw new NoSuchFileException("Avatar image not found.");
        }
    }
}
