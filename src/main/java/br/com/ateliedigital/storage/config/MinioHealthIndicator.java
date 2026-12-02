package br.com.ateliedigital.storage.config;

import io.minio.BucketExistsArgs;
import io.minio.MinioClient;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

/**
 * Saude do armazenamento de midia (contribuidor {@code minio}): o bucket configurado precisa existir. Faz parte do
 * grupo de readiness, pois sem ele o upload de imagens falha (spec de observabilidade, secao 7).
 * Implementa a interface diretamente: sem metodos {@code final}, funciona mesmo atras de proxy CGLIB.
 */
@Component("minio")
public class MinioHealthIndicator implements HealthIndicator {
    private final MinioClient client;
    private final String bucket;

    public MinioHealthIndicator(MinioClient client, StorageProperties properties) {
        this.client = client;
        this.bucket = properties.bucket();
    }

    @Override
    public Health health() {
        try {
            boolean exists = client.bucketExists(BucketExistsArgs.builder().bucket(bucket).build());
            return exists
                    ? Health.up().withDetail("bucket", bucket).build()
                    : Health.down().withDetail("bucket", bucket).withDetail("reason", "bucket not found").build();
        } catch (Exception exception) {
            // So o tipo do erro: a mensagem do cliente S3 pode conter o endpoint/credenciais
            return Health.down().withDetail("bucket", bucket)
                    .withDetail("error", exception.getClass().getSimpleName()).build();
        }
    }
}
