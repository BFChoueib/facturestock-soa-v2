package com.choueib.tax.exception;

import org.springframework.ws.soap.server.endpoint.annotation.FaultCode;
import org.springframework.ws.soap.server.endpoint.annotation.SoapFault;

/**
 * Business request error (blank identifier, empty line list, negative amount...).
 * Mapped to a CLIENT SOAP Fault with an INVALID_REQUEST prefix.
 */
@SoapFault(faultCode = FaultCode.CLIENT)
public class InvalidTaxRequestException extends RuntimeException {

    public InvalidTaxRequestException(String message) {
        super("INVALID_REQUEST: " + message);
    }
}
