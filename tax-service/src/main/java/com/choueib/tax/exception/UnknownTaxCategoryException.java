package com.choueib.tax.exception;

import org.springframework.ws.soap.server.endpoint.annotation.FaultCode;
import org.springframework.ws.soap.server.endpoint.annotation.SoapFault;

/** Requested tax category is not configured in the tax_rate table. */
@SoapFault(faultCode = FaultCode.CLIENT)
public class UnknownTaxCategoryException extends RuntimeException {

    public UnknownTaxCategoryException(String category) {
        super("UNKNOWN_TAX_CATEGORY: '" + category + "' is not a known tax category");
    }
}
