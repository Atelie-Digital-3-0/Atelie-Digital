package br.com.ateliedigital.review.config;

import br.com.ateliedigital.review.integration.ia.IaApiProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;

@Configuration
@EnableConfigurationProperties(IaApiProperties.class)
public class ReviewConfiguration {

    /**
     * Cliente dedicado a atelie-ia-api: usa timeouts proprios porque a geracao do resumo (catalogo + LLM) passa
     * facilmente do {@code atelie.http.read-timeout} usado pelas demais integracoes.
     */
    @Bean
    public RestClient iaApiRestClient(RestClient.Builder builder, IaApiProperties properties) {
        HttpClient httpClient = HttpClient.newBuilder().connectTimeout(properties.connectTimeout()).build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(properties.readTimeout());
        return builder.baseUrl(properties.baseUrl()).requestFactory(requestFactory).build();
    }
}
