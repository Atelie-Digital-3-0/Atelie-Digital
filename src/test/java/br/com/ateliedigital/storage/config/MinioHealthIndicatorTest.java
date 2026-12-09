package br.com.ateliedigital.storage.config;

import io.minio.BucketExistsArgs;
import io.minio.MinioClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.Status;
import org.springframework.util.unit.DataSize;

import java.io.IOException;
import java.net.ConnectException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Testes unitarios (sem MinIO e sem Docker) do indicador de saude do armazenamento: {@link MinioClient} mockado.
 * <p>
 * Tecnica: <b>classes de equivalencia</b> da consulta ao bucket (existe, nao existe, erro) e verificacao de que o
 * detalhe de erro expoe so o tipo da excecao (a mensagem pode conter endpoint/credenciais).
 */
class MinioHealthIndicatorTest {
    private static final StorageProperties PROPERTIES = new StorageProperties("http://minio:9000",
            "https://cdn.atelie.test", "access", "secret", "atelie-media", DataSize.ofMegabytes(5));
    private MinioClient client;
    private MinioHealthIndicator indicator;

    @BeforeEach
    void setUp() {
        client = mock(MinioClient.class);
        indicator = new MinioHealthIndicator(client, PROPERTIES);
    }

    @Test
    @DisplayName("bucket existe -> UP com o nome do bucket consultado")
    void up() throws Exception {
        when(client.bucketExists(any(BucketExistsArgs.class))).thenReturn(true);

        Health health = indicator.health();

        assertThat(health.getStatus()).isEqualTo(Status.UP);
        assertThat(health.getDetails()).containsExactlyEntriesOf(java.util.Map.of("bucket", "atelie-media"));
        ArgumentCaptor<BucketExistsArgs> args = ArgumentCaptor.forClass(BucketExistsArgs.class);
        verify(client).bucketExists(args.capture());
        assertThat(args.getValue().bucket()).isEqualTo("atelie-media");
    }

    @Test
    @DisplayName("bucket nao existe -> DOWN com o motivo")
    void bucketMissing() throws Exception {
        when(client.bucketExists(any(BucketExistsArgs.class))).thenReturn(false);

        Health health = indicator.health();

        assertThat(health.getStatus()).isEqualTo(Status.DOWN);
        assertThat(health.getDetails()).containsEntry("bucket", "atelie-media").containsEntry("reason", "bucket not found");
    }

    @Test
    @DisplayName("erro no cliente S3 -> DOWN so com o tipo do erro (sem a mensagem)")
    void clientError() throws Exception {
        when(client.bucketExists(any(BucketExistsArgs.class)))
                .thenAnswer(invocation -> { throw new ConnectException("http://access:secret@minio:9000 refused"); });

        Health health = indicator.health();

        assertThat(health.getStatus()).isEqualTo(Status.DOWN);
        assertThat(health.getDetails()).containsEntry("error", "ConnectException").doesNotContainKey("reason");
        assertThat(health.getDetails().values()).noneMatch(value -> value.toString().contains("secret"));
    }

    @Test
    @DisplayName("erro de I/O generico tambem vira DOWN (o indicador nunca lanca)")
    void ioError() throws Exception {
        when(client.bucketExists(any(BucketExistsArgs.class))).thenAnswer(invocation -> { throw new IOException("boom"); });

        assertThat(indicator.health().getDetails()).containsEntry("error", "IOException");
    }

    @Test
    @DisplayName("StorageConfiguration cria o MinioClient a partir das propriedades sem conectar")
    void configurationBuildsClient() {
        assertThat(new StorageConfiguration().minioClient(PROPERTIES)).isNotNull();
    }
}
