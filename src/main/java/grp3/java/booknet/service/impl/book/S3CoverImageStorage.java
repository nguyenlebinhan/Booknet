package grp3.java.booknet.service.impl.book;

import grp3.java.booknet.service.book.CoverImageStorage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Iterator;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Production implementation of {@link CoverImageStorage} backed by Amazon S3, so cover images
 * survive Fargate task replacement without an EFS mount. Mirrors the local implementation's
 * validation rules and {@code /covers/<uuid>.(jpg|png)} naming so {@code CoverImageController}
 * does not need to change.
 */
@Slf4j
@Service
@Profile("prod")
public class S3CoverImageStorage implements CoverImageStorage {

    private static final long MAX_IMAGE_SIZE = 5L * 1024 * 1024;
    private static final long MAX_IMAGE_PIXELS = 20_000_000L;
    private static final String KEY_PREFIX = "covers/";
    private static final Pattern STORED_FILE_NAME =
            Pattern.compile("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.(jpg|png)$");

    private final S3Client s3Client;
    private final String bucket;

    public S3CoverImageStorage(
            S3Client s3Client,
            @Value("${app.storage.s3-bucket:}") String bucket) {
        this.s3Client = s3Client;
        this.bucket = bucket;
    }

    @Override
    public String store(MultipartFile image) {
        if (image == null || image.isEmpty()) {
            return null;
        }
        if (image.getSize() > MAX_IMAGE_SIZE) {
            throw new IllegalArgumentException("Cover image must not exceed 5 MB.");
        }

        byte[] content;
        String extension;
        String contentType;
        try {
            content = image.getBytes();
            extension = detectAndValidateImage(content);
            contentType = extension.equals(".png") ? "image/png" : "image/jpeg";
        } catch (IOException ex) {
            throw new IllegalArgumentException("The selected cover image could not be read as a valid JPEG or PNG.", ex);
        }

        String fileName = UUID.randomUUID() + extension;
        try {
            s3Client.putObject(
                    PutObjectRequest.builder()
                            .bucket(bucket)
                            .key(KEY_PREFIX + fileName)
                            .contentType(contentType)
                            .build(),
                    RequestBody.fromBytes(content));
            return "/covers/" + fileName;
        } catch (S3Exception ex) {
            throw new IllegalStateException("Unable to store the cover image in S3.", ex);
        }
    }

    @Override
    public Resource load(String fileName) throws IOException {
        if (fileName == null || !STORED_FILE_NAME.matcher(fileName).matches()) {
            throw new java.nio.file.NoSuchFileException("Cover image not found.");
        }
        try {
            byte[] bytes = s3Client.getObject(
                            GetObjectRequest.builder().bucket(bucket).key(KEY_PREFIX + fileName).build())
                    .readAllBytes();
            return new ByteArrayResource(bytes);
        } catch (NoSuchKeyException ex) {
            throw new java.nio.file.NoSuchFileException("Cover image not found.");
        }
    }

    @Override
    public void delete(String coverUrl) {
        if (coverUrl == null || !coverUrl.startsWith("/covers/")) {
            return;
        }

        String fileName = coverUrl.substring("/covers/".length());
        if (!STORED_FILE_NAME.matcher(fileName).matches()) {
            throw new IllegalArgumentException("Invalid stored cover image reference.");
        }

        s3Client.deleteObject(
                DeleteObjectRequest.builder().bucket(bucket).key(KEY_PREFIX + fileName).build());
    }

    private static String detectAndValidateImage(byte[] content) throws IOException {
        try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(content))) {
            if (input == null) {
                throw new IllegalArgumentException("Choose a valid JPEG or PNG cover image.");
            }

            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                throw new IllegalArgumentException("Only JPEG and PNG cover images are supported.");
            }

            ImageReader reader = readers.next();
            try {
                reader.setInput(input, true, true);
                String format = reader.getFormatName().toLowerCase(Locale.ROOT);
                if (!format.equals("jpeg") && !format.equals("jpg") && !format.equals("png")) {
                    throw new IllegalArgumentException("Only JPEG and PNG cover images are supported.");
                }

                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width <= 0 || height <= 0 || (long) width * height > MAX_IMAGE_PIXELS) {
                    throw new IllegalArgumentException("The cover image dimensions are too large.");
                }
                BufferedImage decoded = reader.read(0);
                if (decoded == null) {
                    throw new IllegalArgumentException("Choose a valid JPEG or PNG cover image.");
                }
                decoded.flush();
                return format.equals("png") ? ".png" : ".jpg";
            } finally {
                reader.dispose();
            }
        }
    }
}
