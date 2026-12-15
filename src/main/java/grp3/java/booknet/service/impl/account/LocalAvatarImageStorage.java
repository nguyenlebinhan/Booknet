package grp3.java.booknet.service.impl.account;

import grp3.java.booknet.service.account.AvatarImageStorage;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.UUID;
import java.util.regex.Pattern;

/** Local-disk avatar storage for the "local"/"test" profiles. Mount a volume onto the configured
 * location to persist avatars across restarts; see {@code S3AvatarImageStorage} for production. */
@Service
@Profile("!prod")
public class LocalAvatarImageStorage implements AvatarImageStorage {

    private static final Pattern STORED_FILE_NAME =
            Pattern.compile("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}_\\d+$");

    private final Path storageDirectory;

    public LocalAvatarImageStorage(
            @Value("${app.storage.avatars-location:uploads/avatars}") String storageLocation) {
        this.storageDirectory = Path.of(storageLocation).toAbsolutePath().normalize();
    }

    @Override
    public String store(MultipartFile file, Long userId) throws IOException {
        String filename = UUID.randomUUID() + "_" + System.currentTimeMillis();
        Files.createDirectories(storageDirectory);
        Path filePath = storageDirectory.resolve(filename);
        Files.write(filePath, file.getBytes());
        return "/avatars/" + filename;
    }

    @Override
    public Resource load(String fileName) throws IOException {
        if (fileName == null || !STORED_FILE_NAME.matcher(fileName).matches()) {
            throw new NoSuchFileException("Avatar image not found.");
        }
        Path target = storageDirectory.resolve(fileName).normalize();
        if (!target.startsWith(storageDirectory) || !Files.isRegularFile(target)) {
            throw new NoSuchFileException("Avatar image not found.");
        }
        return new FileSystemResource(target);
    }
}
