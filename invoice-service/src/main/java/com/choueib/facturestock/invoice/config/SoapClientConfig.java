package com.choueib.facturestock.invoice.config;

import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.oxm.jaxb.Jaxb2Marshaller;
import org.springframework.ws.client.core.WebServiceTemplate;
import org.springframework.ws.transport.http.ClientHttpRequestMessageSender;

@Configuration
public class SoapClientConfig {

    @Bean
    public Jaxb2Marshaller taxMarshaller() {
        Jaxb2Marshaller marshaller = new Jaxb2Marshaller();
        marshaller.setContextPath("com.choueib.facturestock.tax.ws");
        return marshaller;
    }

    @Bean
    public WebServiceTemplate taxWebServiceTemplate(
            @Value("${app.tax.uri}") String taxUri,
            Jaxb2Marshaller taxMarshaller) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofMillis(2000));
        requestFactory.setReadTimeout(Duration.ofMillis(3000));

        WebServiceTemplate template = new WebServiceTemplate();
        template.setDefaultUri(taxUri);
        template.setMarshaller(taxMarshaller);
        template.setUnmarshaller(taxMarshaller);
        template.setMessageSender(new ClientHttpRequestMessageSender(requestFactory));
        return template;
    }
}
