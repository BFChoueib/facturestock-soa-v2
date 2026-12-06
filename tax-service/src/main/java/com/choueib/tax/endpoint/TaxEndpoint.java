package com.choueib.tax.endpoint;

import com.choueib.tax.service.TaxCalculationService;
import com.choueib.tax.service.TaxIdValidator;
import com.choueib.tax.ws.ComputeTaxRequest;
import com.choueib.tax.ws.ComputeTaxResponse;
import com.choueib.tax.ws.ValidateTaxIdRequest;
import com.choueib.tax.ws.ValidateTaxIdResponse;
import org.springframework.ws.server.endpoint.annotation.Endpoint;
import org.springframework.ws.server.endpoint.annotation.PayloadRoot;
import org.springframework.ws.server.endpoint.annotation.RequestPayload;
import org.springframework.ws.server.endpoint.annotation.ResponsePayload;

@Endpoint
public class TaxEndpoint {

    private static final String NAMESPACE = "http://facturestock.com/tax/v1";

    private final TaxIdValidator taxIdValidator;
    private final TaxCalculationService taxCalculationService;

    public TaxEndpoint(TaxIdValidator taxIdValidator, TaxCalculationService taxCalculationService) {
        this.taxIdValidator = taxIdValidator;
        this.taxCalculationService = taxCalculationService;
    }

    @PayloadRoot(namespace = NAMESPACE, localPart = "ValidateTaxIdRequest")
    @ResponsePayload
    public ValidateTaxIdResponse validateTaxId(@RequestPayload ValidateTaxIdRequest request) {
        TaxIdValidator.ValidationResult result = taxIdValidator.validate(request.getTaxId());
        ValidateTaxIdResponse response = new ValidateTaxIdResponse();
        response.setTaxId(result.taxId());
        response.setValid(result.valid());
        response.setMessage(result.message());
        return response;
    }

    @PayloadRoot(namespace = NAMESPACE, localPart = "ComputeTaxRequest")
    @ResponsePayload
    public ComputeTaxResponse computeTax(@RequestPayload ComputeTaxRequest request) {
        return taxCalculationService.compute(request);
    }
}
