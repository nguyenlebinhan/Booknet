package grp3.java.booknet.service.account;

import org.springframework.core.io.Resource;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;

public interface AvatarImageStorage {

    String store(MultipartFile file, Long userId) throws IOException;

    Resource load(String fileName) throws IOException;
}
