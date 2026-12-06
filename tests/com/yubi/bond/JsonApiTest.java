package com.yubi.bond;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;

public class JsonApiTest {
    private static final String BOND = "{\"id\":\"X\",\"couponRate\":0.08,\"frequency\":2,\"issueDate\":\"2020-06-30\","
            + "\"maturityDate\":\"2030-06-30\",\"dayCount\":\"THIRTY_360\"}";

    @Test
    public void jsonRoundTripPreservesPrecisionAndEscapes() {
        Object o = Json.parse("{\"a\":[1,2.50,\"x\\n\\\"y\\\"\\u0041\",true,null],\"n\":0.1234567890123456789012345}");
        Map<?, ?> m = (Map<?, ?>) o;
        Check.eq(new BigDecimal("0.1234567890123456789012345"), m.get("n"), "BigDecimal kept exactly");
        Check.eq("x\n\"y\"A", ((List<?>) m.get("a")).get(2), "escapes decoded");
        Object again = Json.parse(Json.write(o));
        Check.eq(o, again, "write/parse round trip");
    }

    @Test
    public void malformedJsonRejected() {
        for (String bad : new String[] {"[1,]", "{", "{\"a\"}", "[1 2]", "{} x", "", "tru", "\"abc", "[\"\\q\"]", "-", "{1:2}"})
            Check.rejects(() -> Json.parse(bad), "malformed: " + bad);
        Check.rejects(() -> Json.parse("[".repeat(200) + "]".repeat(200)), "nesting bomb");
    }

    @Test
    public void restApiEndToEnd() throws Exception {
        ApiServer srv = new ApiServer(0);
        srv.start();
        try {
            String base = "http://127.0.0.1:" + srv.port();
            HttpClient http = HttpClient.newHttpClient();

            Check.eq(200, send(http, "GET", base + "/health", null).statusCode(), "health");

            HttpResponse<String> price = send(http, "POST", base + "/price",
                    "{\"bond\":" + BOND + ",\"settle\":\"2020-06-30\",\"yield\":0.10}");
            Check.eq(200, price.statusCode(), "price status");
            Map<?, ?> pm = (Map<?, ?>) Json.parse(price.body());
            Check.near("87.5378", (BigDecimal) pm.get("cleanPrice"), "0.00005", "API clean price");

            HttpResponse<String> back = send(http, "POST", base + "/price",
                    "{\"bond\":" + BOND + ",\"settle\":\"2020-06-30\",\"cleanPrice\":" + pm.get("cleanPrice") + "}");
            Check.near("0.1", (BigDecimal) ((Map<?, ?>) Json.parse(back.body())).get("yield"), "1e-9", "API yield from price");

            HttpResponse<String> cf = send(http, "POST", base + "/cashflows", "{\"bond\":" + BOND + ",\"settle\":\"2020-06-30\"}");
            Check.eq(21, ((List<?>) ((Map<?, ?>) Json.parse(cf.body())).get("cashFlows")).size(), "cash flow count");

            StringBuilder reqs = new StringBuilder("{\"requests\":[");
            for (int i = 0; i < 25; i++) {
                if (i > 0) reqs.append(',');
                reqs.append("{\"bond\":").append(BOND).append(",\"settle\":\"2021-06-30\",\"yield\":0.0").append(5 + i % 5).append("}");
            }
            HttpResponse<String> batch = send(http, "POST", base + "/batch", reqs.append("]}").toString());
            Check.eq(200, batch.statusCode(), "batch status");
            Check.eq(25, ((List<?>) ((Map<?, ?>) Json.parse(batch.body())).get("results")).size(), "batch size");

            HttpResponse<String> el = send(http, "POST", base + "/elasticity",
                    "{\"prices\":[100,101,102,103],\"quantities\":[1000,980.1,960.4,941.2],\"unitCost\":100}");
            Check.eq(200, el.statusCode(), "elasticity status");

            // adversarial requests
            Check.eq(400, send(http, "POST", base + "/price", "{\"bond\":" + BOND + ",\"settle\":\"not-a-date\",\"yield\":0.1}").statusCode(), "bad date");
            Check.eq(400, send(http, "POST", base + "/price", "{\"bond\":" + BOND + ",\"settle\":\"2020-06-30\"}").statusCode(), "neither yield nor price");
            Check.eq(400, send(http, "POST", base + "/price", "{\"bond\":" + BOND + ",\"settle\":\"2020-06-30\",\"yield\":0.1,\"cleanPrice\":99}").statusCode(), "both yield and price");
            Check.eq(400, send(http, "POST", base + "/price", "{\"bond\":{},\"settle\":\"2020-06-30\",\"yield\":0.1}").statusCode(), "empty bond");
            Check.eq(400, send(http, "POST", base + "/price", "[1,2,3]").statusCode(), "wrong JSON shape");
            Check.eq(400, send(http, "POST", base + "/price", "{broken").statusCode(), "broken JSON");
            Check.eq(400, send(http, "POST", base + "/price", "{\"bond\":" + BOND + ",\"settle\":\"2031-01-01\",\"yield\":0.1}").statusCode(), "settle after maturity");
            Check.eq(400, send(http, "POST", base + "/price", " ".repeat((1 << 20) + 10)).statusCode(), "oversize body");
            Check.eq(405, send(http, "GET", base + "/price", null).statusCode(), "GET on POST route");
            Check.eq(404, send(http, "GET", base + "/nope", null).statusCode(), "unknown route");
        } finally {
            srv.stop();
        }
    }

    private static HttpResponse<String> send(HttpClient http, String method, String url, String body) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url));
        if (body == null) b.method(method, HttpRequest.BodyPublishers.noBody());
        else b.header("Content-Type", "application/json").method(method, HttpRequest.BodyPublishers.ofString(body));
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }
}
