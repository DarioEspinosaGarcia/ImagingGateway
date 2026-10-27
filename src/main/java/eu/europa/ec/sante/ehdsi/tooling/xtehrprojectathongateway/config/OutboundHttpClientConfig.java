package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.config;

import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.client5.http.ssl.ClientTlsStrategyBuilder;
import org.apache.hc.client5.http.ssl.DefaultHostnameVerifier;
import org.apache.hc.client5.http.ssl.HostnameVerificationPolicy;
import org.apache.hc.core5.http.ssl.TLS;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.util.StringUtils;

import javax.net.ssl.KeyManager;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.util.Arrays;
import java.util.Collection;

@Configuration
public class OutboundHttpClientConfig {

    private final String gatewayMode;
    private final String caCertificatePath;
    private final String clientKeyStorePath;
    private final String clientKeyStorePasswordFile;

    public OutboundHttpClientConfig(
            @Value("${gateway.mode:initiating}")
            String gatewayMode,

            @Value("${gateway.outbound.tls.ca-certificate:}")
            String caCertificatePath,

            @Value("${gateway.outbound.tls.key-store:}")
            String clientKeyStorePath,

            @Value("${gateway.outbound.tls.key-store-password-file:}")
            String clientKeyStorePasswordFile
    ) {
        this.gatewayMode = gatewayMode;
        this.caCertificatePath = caCertificatePath;
        this.clientKeyStorePath = clientKeyStorePath;
        this.clientKeyStorePasswordFile = clientKeyStorePasswordFile;
    }

    @Bean
    public HttpComponentsClientHttpRequestFactory outboundRequestFactory()
            throws Exception {

        validateConfiguration();

        SSLContext sslContext = buildSslContext();

        var tlsStrategy = ClientTlsStrategyBuilder.create()
                .setSslContext(sslContext)
                .setTlsVersions(TLS.V_1_2, TLS.V_1_3)
                .setHostnameVerifier(new DefaultHostnameVerifier())
                .setHostVerificationPolicy(HostnameVerificationPolicy.BOTH)
                .buildClassic();

        var connectionManager =
                PoolingHttpClientConnectionManagerBuilder.create()
                        .setTlsSocketStrategy(tlsStrategy)
                        .build();

        CloseableHttpClient httpClient = HttpClients.custom()
                .setConnectionManager(connectionManager)
                .disableRedirectHandling()
                .build();

        return new HttpComponentsClientHttpRequestFactory(httpClient);
    }

    private void validateConfiguration() {

        boolean hasCa = StringUtils.hasText(caCertificatePath);
        boolean hasKeyStore = StringUtils.hasText(clientKeyStorePath);
        boolean hasPassword = StringUtils.hasText(clientKeyStorePasswordFile);

        // This PoC requires mTLS for IRG -> DICOM Proxy.
        if ("responding".equalsIgnoreCase(gatewayMode)
                && (!hasCa || !hasKeyStore || !hasPassword)) {

            throw new IllegalStateException(
                    "Responding Gateway requires outbound mTLS: "
                    + "CA certificate, client keystore and password file"
            );
        }

        // Also reject incomplete configurations in other modes.
        if (hasKeyStore != hasPassword) {
            throw new IllegalStateException(
                    "Client keystore and password file must be configured together"
            );
        }
    }

    private SSLContext buildSslContext() throws Exception {

        TrustManager[] trustManagers = loadTrustManagers();
        KeyManager[] keyManagers = loadKeyManagers();

        SSLContext sslContext = SSLContext.getInstance("TLS");

        sslContext.init(
                keyManagers,
                trustManagers,
                new SecureRandom()
        );

        return sslContext;
    }

    private TrustManager[] loadTrustManagers() throws Exception {

        TrustManagerFactory factory =
                TrustManagerFactory.getInstance(
                        TrustManagerFactory.getDefaultAlgorithm()
                );

        // IIG: fall back to JVM truststore if no custom CA is set.
        if (!StringUtils.hasText(caCertificatePath)) {
            factory.init((KeyStore) null);
            return factory.getTrustManagers();
        }

        KeyStore trustStore = KeyStore.getInstance("PKCS12");
        trustStore.load(null, null);

        CertificateFactory certificateFactory =
                CertificateFactory.getInstance("X.509");

        Collection<? extends Certificate> certificates;

        try (InputStream input = Files.newInputStream(
                Path.of(caCertificatePath))) {

            certificates = certificateFactory.generateCertificates(input);
        }

        if (certificates.isEmpty()) {
            throw new IllegalStateException(
                    "No certificates found in outbound CA file"
            );
        }

        int index = 0;

        for (Certificate certificate : certificates) {
            trustStore.setCertificateEntry(
                    "trusted-ca-" + index++,
                    certificate
            );
        }

        factory.init(trustStore);

        return factory.getTrustManagers();
    }

    private KeyManager[] loadKeyManagers() throws Exception {

        if (!StringUtils.hasText(clientKeyStorePath)) {
            return null;
        }

        String passwordText = Files.readString(
                Path.of(clientKeyStorePasswordFile),
                StandardCharsets.UTF_8
        ).replaceFirst("\\r?\\n$", "");

        if (passwordText.isEmpty()) {
            throw new IllegalStateException(
                    "Outbound PKCS12 password is empty"
            );
        }

        char[] password = passwordText.toCharArray();

        try {
            KeyStore keyStore = KeyStore.getInstance("PKCS12");

            try (InputStream input = Files.newInputStream(
                    Path.of(clientKeyStorePath))) {

                keyStore.load(input, password);
            }

            if (keyStore.size() == 0) {
                throw new IllegalStateException(
                        "Outbound client keystore is empty"
                );
            }

            KeyManagerFactory factory =
                    KeyManagerFactory.getInstance(
                            KeyManagerFactory.getDefaultAlgorithm()
                    );

            factory.init(keyStore, password);

            return factory.getKeyManagers();

        } finally {
            Arrays.fill(password, '\0');
        }
    }
}
