package com.superhumans.prosthesismanufacturing.service;

import com.superhumans.exception.BusinessException;

/** A participant lost eligibility, or an instance is no longer transferable. */
public class DelegationInvalidException extends BusinessException {

    public DelegationInvalidException(String message) {
        super("DELEGATION_INVALID", message);
    }
}