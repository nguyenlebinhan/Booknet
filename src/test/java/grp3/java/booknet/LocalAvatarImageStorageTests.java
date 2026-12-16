package grp3.java.booknet;

import grp3.java.booknet.service.impl.account.LocalAvatarImageStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LocalAvatarImageStorageTests {

    @TempDir
    Path storageDirectory;

    @Test
    void storesFileUsingGeneratedNameAndCanLoadIt() throws IOException {
        LocalAvatarImageStorage storage = new LocalAvatarImageStorage(storageDirectory.toString());
        MockMultipartFile file = new MockMultipartFile("avatarFile", "me.png", "image/png", "pixels".getBytes());

        String avatarUrl = storage.store(file, 1L);
        String fileName = avatarUrl.substring("/avatars/".length());

        assertThat(avatarUrl).matches("/avatars/[0-9a-f-]{36}_\\d+");
        assertThat(storage.load(fileName).getInputStream().readAllBytes()).isEqualTo("pixels".getBytes());
        assertThat(Files.exists(storageDirectory.resolve(fileName))).isTrue();
    }

    @Test
    void rejectsPathTraversalWhenLoadingStoredFiles() {
        LocalAvatarImageStorage storage = new LocalAvatarImageStorage(storageDirectory.toString());

        assertThatThrownBy(() -> storage.load("../secret"))
                .isInstanceOf(NoSuchFileException.class);
    }

    @Test
    void rejectsLoadingAFileNameThatDoesNotMatchTheStoredNamingPattern() {
        LocalAvatarImageStorage storage = new LocalAvatarImageStorage(storageDirectory.toString());

        assertThatThrownBy(() -> storage.load("not-a-valid-name"))
                .isInstanceOf(NoSuchFileException.class);
    }
}
