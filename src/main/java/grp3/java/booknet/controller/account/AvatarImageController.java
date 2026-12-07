package grp3.java.booknet.controller.account;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.Locale;
import java.util.regex.Pattern;

@Controller
@RequiredArgsConstructor
public class AvatarImageController {

    @Value("${app.storage.avatars-location:uploads/avatars}")
    private String avatarsLocation;

    private static final Pattern STORED_FILE_NAME = Pattern.compile("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}_\\d+$");

    @GetMapping("/avatars/{fileName}")
    public ResponseEntity<Resource> avatarImage(@PathVariable String fileName) {
        try {
            if (fileName == null || !STORED_FILE_NAME.matcher(fileName).matches()) {
                throw new java.nio.file.NoSuchFileException("Avatar image not found.");
            }

            Path uploadDir = Paths.get(avatarsLocation).toAbsolutePath().normalize();
            Path target = uploadDir.resolve(fileName).normalize();

            if (!target.startsWith(uploadDir) || !Files.isRegularFile(target)) {
                throw new java.nio.file.NoSuchFileException("Avatar image not found.");
            }

            Resource image = new FileSystemResource(target);
            MediaType contentType = fileName.toLowerCase(Locale.ROOT).endsWith(".png")
                    ? MediaType.IMAGE_PNG
                    : MediaType.IMAGE_JPEG;

            return ResponseEntity.ok()
                    .contentType(contentType)
                    .cacheControl(CacheControl.maxAge(Duration.ofDays(30)).cachePublic())
                    .header("X-Content-Type-Options", "nosniff")
                    .body(image);
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Avatar image not found.", ex);
        }
    }
}
