package grp3.java.booknet.config.storage;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import software.amazon.awssdk.services.s3.S3Client;

/** Only active in production: supplies the S3 client that {@code S3CoverImageStorage} uses. */
@Configuration
@Profile("prod")
public class S3StorageConfig {

    @Bean
    public S3Client s3Client() {
        return S3Client.builder().build();
    }
}
