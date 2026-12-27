package tomato_live.support;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Chat completions with tool calling, as offered by many vendors. */
@Component
public class OpenAiCompatibleProvider implements LlmProvider {

    private final ObjectMapper mapper;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    private final String provider;
    private final String url;
    private final String key;
    private final String model;
    private final long timeoutSeconds;

    public OpenAiCompatibleProvider(ObjectMapper mapper,
                                    @Value("${app.llm.provider}") String provider,
                                    @Value("${app.llm.url:}") String url,
                                    @Value("${app.llm.key:}") String key,
                                    @Value("${app.llm.model:}") String model,
                                    @Value("${app.llm.timeout-seconds}") long timeoutSeconds) {
        this.mapper = mapper;
        this.provider = provider;
        this.url = url;
        this.key = key;
        this.model = model;
        this.timeoutSeconds = timeoutSeconds;
    }

    @Override
    public boolean configured() {
        return provider.equalsIgnoreCase("openai") && !url.isBlank() && !key.isBlank() && !model.isBlank();
    }

    @Override
    public Turn chat(List<Object> messages, List<ToolSpec> tools) throws Exception {
        List<Object> functions = tools.stream()
                .<Object>map(t -> Map.of("type", "function", "function", Map.of(
                        "name", t.name(), "description", t.description(), "parameters", t.parameters())))
                .toList();
        String body = mapper.writeValueAsString(Map.of(
                "model", model, "messages", messages, "tools", functions, "temperature", 0));
        HttpResponse<String> response = http.send(HttpRequest.newBuilder(URI.create(url))
                        .timeout(Duration.ofSeconds(timeoutSeconds))
                        .header("Authorization", "Bearer " + key)
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IllegalStateException("LLM returned HTTP " + response.statusCode());
        }
        Map<?, ?> reply = mapper.readValue(response.body(), Map.class);
        Map<?, ?> message = (Map<?, ?>) ((Map<?, ?>) ((List<?>) reply.get("choices")).get(0)).get("message");

        List<ToolRequest> requests = new ArrayList<>();
        if (message.get("tool_calls") instanceof List<?> calls) {
            for (Object raw : calls) {
                Map<?, ?> call = (Map<?, ?>) raw;
                Map<?, ?> function = (Map<?, ?>) call.get("function");
                Object arguments = function.get("arguments");
                Map<?, ?> parsed = arguments == null || arguments.toString().isBlank()
                        ? Map.of() : mapper.readValue(arguments.toString(), Map.class);
                requests.add(new ToolRequest(String.valueOf(call.get("id")),
                        String.valueOf(function.get("name")), parsed));
            }
        }
        Object content = message.get("content");
        return new Turn(content == null ? null : content.toString().trim(), requests, message);
    }
}
