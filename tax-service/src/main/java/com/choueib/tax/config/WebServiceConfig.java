package com.choueib.tax.config;

import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.ws.config.annotation.EnableWs;
import org.springframework.ws.soap.server.endpoint.SoapFaultAnnotationExceptionResolver;
import org.springframework.ws.soap.server.endpoint.SoapFaultDefinition;
import org.springframework.ws.transport.http.MessageDispatcherServlet;
import org.springframework.ws.wsdl.wsdl11.DefaultWsdl11Definition;
import org.springframework.xml.xsd.SimpleXsdSchema;
import org.springframework.xml.xsd.XsdSchema;

/**
 * Contract-first SOAP wiring: the WSDL is generated at runtime from tax.xsd
 * (published at /ws/tax.wsdl), never written by hand.
 */
@EnableWs
@Configuration
public class WebServiceConfig {

    public static final String NAMESPACE = "http://facturestock.com/tax/v1";

    @Bean
    public ServletRegistrationBean<MessageDispatcherServlet> messageDispatcherServlet(ApplicationContext context) {
        MessageDispatcherServlet servlet = new MessageDispatcherServlet();
        servlet.setApplicationContext(context);
        servlet.setTransformWsdlLocations(true);
        return new ServletRegistrationBean<>(servlet, "/ws/*");
    }

    @Bean(name = "tax")
    public DefaultWsdl11Definition taxWsdl(XsdSchema taxSchema) {
        DefaultWsdl11Definition definition = new DefaultWsdl11Definition();
        definition.setPortTypeName("TaxPort");
        definition.setLocationUri("/ws");
        definition.setTargetNamespace(NAMESPACE);
        definition.setSchema(taxSchema);
        return definition;
    }

    @Bean
    public XsdSchema taxSchema() {
        return new SimpleXsdSchema(new ClassPathResource("xsd/tax.xsd"));
    }

    /**
     * Turns @SoapFault-annotated exceptions into SOAP Faults. When an exception carries
     * no annotation detail the resolver falls back to a SERVER fault.
     */
    @Bean
    public SoapFaultAnnotationExceptionResolver defaultFaultExceptionResolver() {
        SoapFaultAnnotationExceptionResolver resolver = new SoapFaultAnnotationExceptionResolver();
        resolver.setOrder(0);
        SoapFaultDefinition defaultFault = new SoapFaultDefinition();
        defaultFault.setFaultCode(SoapFaultDefinition.SERVER);
        resolver.setDefaultFault(defaultFault);
        return resolver;
    }
}
