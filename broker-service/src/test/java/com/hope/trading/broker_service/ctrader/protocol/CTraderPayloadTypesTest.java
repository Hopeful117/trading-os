package com.hope.trading.broker_service.ctrader.protocol;

import com.hope.trading.ctrader.openapi.protocol.CTraderPayloadTypes;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.lang.reflect.Modifier;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Compares our message numbers with the official enum ProtoOAPayloadType, copied on 2026-12-29 from
 * OpenApiModelMessages.proto in github.com/spotware/openapi-proto-messages. Copy the numbers from that file, never
 * from our own code: a wrong number once sent a "change stop loss and take profit" request instead of a close.
 */
class CTraderPayloadTypesTest {
    private static final String OFFICIAL = """
            APPLICATION_AUTH_REQUEST, PROTO_OA_APPLICATION_AUTH_REQ, 2100
            APPLICATION_AUTH_RESPONSE, PROTO_OA_APPLICATION_AUTH_RES, 2101
            ACCOUNT_AUTH_REQUEST, PROTO_OA_ACCOUNT_AUTH_REQ, 2102
            ACCOUNT_AUTH_RESPONSE, PROTO_OA_ACCOUNT_AUTH_RES, 2103
            ERROR_RESPONSE, PROTO_OA_ERROR_RES, 2142
            ACCOUNT_DISCONNECT_EVENT, PROTO_OA_ACCOUNT_DISCONNECT_EVENT, 2164
            ACCOUNT_LIST_REQUEST, PROTO_OA_GET_ACCOUNTS_BY_ACCESS_TOKEN_REQ, 2149
            ACCOUNT_LIST_RESPONSE, PROTO_OA_GET_ACCOUNTS_BY_ACCESS_TOKEN_RES, 2150
            TRADER_REQUEST, PROTO_OA_TRADER_REQ, 2121
            TRADER_RESPONSE, PROTO_OA_TRADER_RES, 2122
            RECONCILE_REQUEST, PROTO_OA_RECONCILE_REQ, 2124
            RECONCILE_RESPONSE, PROTO_OA_RECONCILE_RES, 2125
            DEAL_LIST_REQUEST, PROTO_OA_DEAL_LIST_REQ, 2133
            DEAL_LIST_RESPONSE, PROTO_OA_DEAL_LIST_RES, 2134
            ASSET_LIST_REQUEST, PROTO_OA_ASSET_LIST_REQ, 2112
            ASSET_LIST_RESPONSE, PROTO_OA_ASSET_LIST_RES, 2113
            SYMBOL_LIST_REQUEST, PROTO_OA_SYMBOLS_LIST_REQ, 2114
            SYMBOL_LIST_RESPONSE, PROTO_OA_SYMBOLS_LIST_RES, 2115
            POSITION_PNL_REQUEST, PROTO_OA_GET_POSITION_UNREALIZED_PNL_REQ, 2187
            POSITION_PNL_RESPONSE, PROTO_OA_GET_POSITION_UNREALIZED_PNL_RES, 2188
            NEW_ORDER_REQUEST, PROTO_OA_NEW_ORDER_REQ, 2106
            CLOSE_POSITION_REQUEST, PROTO_OA_CLOSE_POSITION_REQ, 2111
            EXECUTION_EVENT, PROTO_OA_EXECUTION_EVENT, 2126
            ORDER_ERROR_EVENT, PROTO_OA_ORDER_ERROR_EVENT, 2132
            ORDER_LIST_REQUEST, PROTO_OA_ORDER_LIST_REQ, 2175
            ORDER_LIST_RESPONSE, PROTO_OA_ORDER_LIST_RES, 2176
            SYMBOL_BY_ID_REQUEST, PROTO_OA_SYMBOL_BY_ID_REQ, 2116
            SYMBOL_BY_ID_RESPONSE, PROTO_OA_SYMBOL_BY_ID_RES, 2117
            SUBSCRIBE_SPOTS_REQUEST, PROTO_OA_SUBSCRIBE_SPOTS_REQ, 2127
            SUBSCRIBE_SPOTS_RESPONSE, PROTO_OA_SUBSCRIBE_SPOTS_RES, 2128
            UNSUBSCRIBE_SPOTS_REQUEST, PROTO_OA_UNSUBSCRIBE_SPOTS_REQ, 2129
            UNSUBSCRIBE_SPOTS_RESPONSE, PROTO_OA_UNSUBSCRIBE_SPOTS_RES, 2130
            SPOT_EVENT, PROTO_OA_SPOT_EVENT, 2131
            SUBSCRIBE_LIVE_TRENDBAR_REQUEST, PROTO_OA_SUBSCRIBE_LIVE_TRENDBAR_REQ, 2135
            UNSUBSCRIBE_LIVE_TRENDBAR_REQUEST, PROTO_OA_UNSUBSCRIBE_LIVE_TRENDBAR_REQ, 2136
            GET_TRENDBARS_REQUEST, PROTO_OA_GET_TRENDBARS_REQ, 2137
            GET_TRENDBARS_RESPONSE, PROTO_OA_GET_TRENDBARS_RES, 2138
            SUBSCRIBE_LIVE_TRENDBAR_RESPONSE, PROTO_OA_SUBSCRIBE_LIVE_TRENDBAR_RES, 2165
            UNSUBSCRIBE_LIVE_TRENDBAR_RESPONSE, PROTO_OA_UNSUBSCRIBE_LIVE_TRENDBAR_RES, 2166
            DEPTH_EVENT, PROTO_OA_DEPTH_EVENT, 2155
            SUBSCRIBE_DEPTH_QUOTES_REQUEST, PROTO_OA_SUBSCRIBE_DEPTH_QUOTES_REQ, 2156
            SUBSCRIBE_DEPTH_QUOTES_RESPONSE, PROTO_OA_SUBSCRIBE_DEPTH_QUOTES_RES, 2157
            UNSUBSCRIBE_DEPTH_QUOTES_REQUEST, PROTO_OA_UNSUBSCRIBE_DEPTH_QUOTES_REQ, 2158
            UNSUBSCRIBE_DEPTH_QUOTES_RESPONSE, PROTO_OA_UNSUBSCRIBE_DEPTH_QUOTES_RES, 2159
            """;

    @ParameterizedTest(name = "{0} is {1}")
    @CsvSource(textBlock = OFFICIAL)
    void usesTheOfficialNumber(String constant, String officialName, int officialNumber) throws Exception {
        assertThat(CTraderPayloadTypes.class.getField(constant).getInt(null)).as(officialName)
                .isEqualTo(officialNumber);
    }

    @Test
    void everyConstantIsCompared() {
        assertThat(Arrays.stream(CTraderPayloadTypes.class.getFields())
                .filter(field -> Modifier.isStatic(field.getModifiers())).map(field -> field.getName()))
                .containsExactlyInAnyOrderElementsOf(OFFICIAL.lines().filter(line -> !line.isBlank())
                        .map(line -> line.strip().split(",")[0]).toList());
    }
}
