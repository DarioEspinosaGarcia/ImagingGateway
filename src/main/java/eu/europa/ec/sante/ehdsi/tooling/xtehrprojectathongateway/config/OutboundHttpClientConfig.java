package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.config;

import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.client5.http.ssl.SSLConnectionSocketFactoryBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;
import java.security.KeyStore;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

@Configuration
public class OutboundHttpClientConfig {

    @Value("${server.ssl.trust-store}")
    private Resource trustStoreResource;

    @Value("${server.ssl.trust-store-password}")
    private String trustStorePassword;

    @Value("${server.ssl.trust-store-type:PKCS12}")
    private String trustStoreType;

    @Bean
    public HttpComponentsClientHttpRequestFactory outboundRequestFactory() throws Exception {
        var sslContext = buildSslContext();

        var socketFactory = SSLConnectionSocketFactoryBuilder.create()
                .setSslContext(sslContext)
                .build();

        var connectionManager = PoolingHttpClientConnectionManagerBuilder.create()
                .setSSLSocketFactory(socketFactory)
                .build();

        CloseableHttpClient httpClient = HttpClients.custom()
                .setConnectionManager(connectionManager)
                .build();

        return new HttpComponentsClientHttpRequestFactory(httpClient);
    }

    private SSLContext buildSslContext() throws Exception {
        // Load the custom truststore
        var customTrustStore = KeyStore.getInstance(trustStoreType);
        try (var is = trustStoreResource.getInputStream()) {
            customTrustStore.load(is, trustStorePassword.toCharArray());
        }

        var customTmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        customTmf.init(customTrustStore);

        // Load the JVM default truststore (contains Let's Encrypt and other public CAs)
        var defaultTmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        defaultTmf.init((KeyStore) null);

        // Combine both into a composite trust manager
        var compositeTrustManager = new CompositeX509TrustManager(
                getX509TrustManagers(defaultTmf),
                getX509TrustManagers(customTmf)
        );

        var sslContext = SSLContext.getInstance("TLS");
        sslContext.init(null, new TrustManager[]{compositeTrustManager}, null);
        return sslContext;
    }

    private List<X509TrustManager> getX509TrustManagers(TrustManagerFactory tmf) {
        List<X509TrustManager> managers = new ArrayList<>();
        for (TrustManager tm : tmf.getTrustManagers()) {
            if (tm instanceof X509TrustManager x509) {
                managers.add(x509);
            }
        }
        return managers;
    }

    private static class CompositeX509TrustManager implements X509TrustManager {
        private final List<X509TrustManager> trustManagers;

        CompositeX509TrustManager(List<X509TrustManager>... managerLists) {
            this.trustManagers = new ArrayList<>();
            for (var list : managerLists) {
                this.trustManagers.addAll(list);
            }
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            CertificateException last = null;
            for (X509TrustManager tm : trustManagers) {
                try {
                    tm.checkClientTrusted(chain, authType);
                    return;
                } catch (CertificateException e) {
                    last = e;
                }
            }
            throw last;
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            CertificateException last = null;
            for (X509TrustManager tm : trustManagers) {
                try {
                    tm.checkServerTrusted(chain, authType);
                    return;
                } catch (CertificateException e) {
                    last = e;
                }
            }
            throw last;
        }

        @Override
        public X509Certificate[] getAcceptedIssuers() {
            List<X509Certificate> certs = new ArrayList<>();
            for (X509TrustManager tm : trustManagers) {
                certs.addAll(Arrays.asList(tm.getAcceptedIssuers()));
            }
            return certs.toArray(new X509Certificate[0]);
        }
    }
}
