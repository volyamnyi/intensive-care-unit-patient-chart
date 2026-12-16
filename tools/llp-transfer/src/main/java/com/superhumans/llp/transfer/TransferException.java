package com.superhumans.llp.transfer;

/** Controlled transfer failure. The message is a bounded code, never row data. */
final class TransferException extends RuntimeException {
    TransferException(String code) {
        super(code);
    }

    TransferException(String code, Throwable cause) {
        super(code, cause);
    }
}
