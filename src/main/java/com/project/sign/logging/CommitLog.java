package com.project.sign.logging;

import org.slf4j.Logger;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

public final class CommitLog {
    private CommitLog() {
    }

    public static void info(Logger logger, String message, Object... arguments) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                logger.info(message, arguments);
            }
        });
    }
}
