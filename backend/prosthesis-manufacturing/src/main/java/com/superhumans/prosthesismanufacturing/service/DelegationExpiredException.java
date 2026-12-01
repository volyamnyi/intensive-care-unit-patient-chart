package com.superhumans.prosthesismanufacturing.service;

import com.superhumans.exception.BusinessException;

/** The request expired before the recipient accepted it. */
public class DelegationExpiredException extends BusinessException {

    public DelegationExpiredException(String message) {
        super("DELEGATION_EXPIRED", message);
    }
}