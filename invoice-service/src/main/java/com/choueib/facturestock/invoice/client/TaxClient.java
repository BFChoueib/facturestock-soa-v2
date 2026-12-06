package com.choueib.facturestock.invoice.client;

import com.choueib.facturestock.tax.ws.ComputeTaxRequest;
import com.choueib.facturestock.tax.ws.ComputeTaxResponse;
import com.choueib.facturestock.tax.ws.TaxableLine;
import com.choueib.facturestock.tax.ws.ValidateTaxIdRequest;
import com.choueib.facturestock.tax.ws.ValidateTaxIdResponse;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import javax.xml.namespace.QName;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.ws.client.core.WebServiceTemplate;
import org.springframework.ws.soap.client.SoapFaultClientException;

/**
 * SOAP client for the tax-authority partner. The WebServiceTemplate uses a 2000 ms connect
 * timeout and a 3000 ms read timeout. SOAP client faults become 422 refusals (never
 * retried); transport failures are retried and open the "tax" circuit breaker. When the
 * partner stays down, tax computation degrades to the configured local rate and tax id
 * validation accepts the identifier with a warning.
 */
@Component
public class TaxClient {

    private static final Logger log = LoggerFactory.getLogger(TaxClient.class);
    private static final int SCALE = 3;

    private final WebServiceTemplate webServiceTemplate;
    private final BigDecimal fallbackRate;
    private final BigDecimal fallbackStampDuty;

    public TaxClient(WebServiceTemplate webServiceTemplate,
                     @Value("${app.tax.fallback-rate:0.19}") BigDecimal fallbackRate,
                     @Value("${app.tax.fallback-stamp-duty:1.000}") BigDecimal fallbackStampDuty) {
        this.webServiceTemplate = webServiceTemplate;
        this.fallbackRate = fallbackRate;
        this.fallbackStampDuty = fallbackStampDuty.setScale(SCALE, RoundingMode.HALF_UP);
    }

    @Retry(name = "tax", fallbackMethod = "computeTaxFallback")
    @CircuitBreaker(name = "tax", fallbackMethod = "computeTaxCircuitFallback")
    public TaxResult computeTax(List<TaxableLine> lines) {
        ComputeTaxRequest request = new ComputeTaxRequest();
        request.getLine().addAll(lines);
        try {
            ComputeTaxResponse response =
                    (ComputeTaxResponse) webServiceTemplate.marshalSendAndReceive(request);
            return new TaxResult(
                    response.getTotalExcludingTax(),
                    response.getTotalTax(),
                    response.getStampDuty(),
                    response.getTotalIncludingTax(),
                    false);
        } catch (SoapFaultClientException ex) {
            throw mapSoapFault(ex);
        } catch (RuntimeException ex) {
            throw new DownstreamCallException("Tax service call failed", ex);
        }
    }

    @Retry(name = "tax", fallbackMethod = "validateTaxIdFallback")
    @CircuitBreaker(name = "tax", fallbackMethod = "validateTaxIdCircuitFallback")
    public TaxIdValidation validateTaxId(String taxId) {
        ValidateTaxIdRequest request = new ValidateTaxIdRequest();
        request.setTaxId(taxId);
        try {
            ValidateTaxIdResponse response =
                    (ValidateTaxIdResponse) webServiceTemplate.marshalSendAndReceive(request);
            return new TaxIdValidation(response.getTaxId(), response.isValid(), response.getMessage());
        } catch (SoapFaultClientException ex) {
            throw mapSoapFault(ex);
        } catch (RuntimeException ex) {
            throw new DownstreamCallException("Tax id validation call failed", ex);
        }
    }

    private TaxResult computeTaxCircuitFallback(List<TaxableLine> lines, Throwable throwable) {
        throw asCallFailure("Tax computation", throwable);
    }

    private TaxResult computeTaxFallback(List<TaxableLine> lines, Throwable throwable) {
        if (throwable instanceof DownstreamRefusedException refused) {
            throw refused;
        }
        log.warn("DEGRADED MODE: tax-service unavailable, computing tax locally at {} plus {} stamp duty",
                fallbackRate, fallbackStampDuty);
        BigDecimal subtotal = lines.stream()
                .map(TaxableLine::getAmount)
                .filter(java.util.Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(SCALE, RoundingMode.HALF_UP);
        BigDecimal tax = subtotal.multiply(fallbackRate).setScale(SCALE, RoundingMode.HALF_UP);
        BigDecimal total = subtotal.add(tax).add(fallbackStampDuty).setScale(SCALE, RoundingMode.HALF_UP);
        return new TaxResult(subtotal, tax, fallbackStampDuty, total, true);
    }

    private TaxIdValidation validateTaxIdCircuitFallback(String taxId, Throwable throwable) {
        throw asCallFailure("Tax id validation", throwable);
    }

    private TaxIdValidation validateTaxIdFallback(String taxId, Throwable throwable) {
        if (throwable instanceof DownstreamRefusedException refused) {
            throw refused;
        }
        log.warn("Tax service unavailable, tax id {} accepted without partner validation", taxId);
        return new TaxIdValidation(taxId, true,
                "Tax service unavailable: tax id accepted without partner validation");
    }

    private RuntimeException asCallFailure(String operation, Throwable throwable) {
        if (throwable instanceof DownstreamRefusedException refused) {
            return refused;
        }
        if (throwable instanceof DownstreamCallException call) {
            return call;
        }
        return new DownstreamCallException(operation + " failed", throwable);
    }

    private RuntimeException mapSoapFault(SoapFaultClientException exception) {
        QName faultCode = exception.getFaultCode();
        boolean clientFault = faultCode == null
                || "Client".equals(faultCode.getLocalPart())
                || "Sender".equals(faultCode.getLocalPart());
        if (!clientFault) {
            return new DownstreamCallException("Tax service server fault", exception);
        }
        String message = exception.getFaultStringOrReason();
        if (message == null || message.isBlank()) {
            message = "Tax request was refused";
        }
        return new DownstreamRefusedException(HttpStatus.UNPROCESSABLE_ENTITY, message);
    }
}
