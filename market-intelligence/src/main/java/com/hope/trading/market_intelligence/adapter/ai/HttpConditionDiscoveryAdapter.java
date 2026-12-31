package com.hope.trading.market_intelligence.adapter.ai;

import com.hope.trading.market_intelligence.application.port.ConditionDiscoveryPort;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "ai.engine.enabled", havingValue = "true")
public class HttpConditionDiscoveryAdapter implements ConditionDiscoveryPort {
    private final AiEngineClient client;

    public HttpConditionDiscoveryAdapter(AiEngineClient client) {
        this.client = client;
    }

    @Override
    public Answer discover(Question question) {
        return client.discoverConditions(question);
    }
}
