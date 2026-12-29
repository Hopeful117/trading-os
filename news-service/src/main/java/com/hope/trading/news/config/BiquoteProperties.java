package com.hope.trading.news.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.URI;

/** Calendar of the euro area and the United Kingdom. The American calendar stays with XOOMAR. */
@ConfigurationProperties(prefix = "news.biquote")
public class BiquoteProperties {
    private boolean enabled;
    private URI baseUrl = URI.create("https://biquote.io");

    public boolean enabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public URI baseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(URI baseUrl) {
        this.baseUrl = baseUrl;
    }
}
