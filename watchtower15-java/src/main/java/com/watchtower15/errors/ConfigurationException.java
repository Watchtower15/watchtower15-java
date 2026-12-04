package com.watchtower15.errors;

/** A refusal before anything is sent: a setting or an argument the SDK cannot use. */
public class ConfigurationException extends WatchTower15Exception {
    private static final long serialVersionUID = 1L;

    /** An exception with a message. */
    public ConfigurationException(String message) {
        super(message);
    }
}
