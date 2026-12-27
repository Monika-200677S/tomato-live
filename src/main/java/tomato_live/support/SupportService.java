package tomato_live.support;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import tomato_live.auth.AuthUser;
import tomato_live.common.ApiException;
import tomato_live.order.OrderService;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class SupportService {

    private static final Logger log = LoggerFactory.getLogger(SupportService.class);
    private static final String SYSTEM = """
            You are Tomato's order support assistant.
            Always call a tool before answering, and state only what tool results say.
            Answer in one or two short plain sentences.
            Mention only the current status, written exactly as returned. Do not list earlier stages.
            Use a number only if the question asks for it, and copy it exactly from the tool result.
            Never write timestamps, dates, IDs or confidence scores.
            If something is unavailable, say it is unavailable.""";

    private final SupportTools tools;
    private final LlmProvider llm;
    private final OrderService orders;
    private final ObjectMapper mapper;

    public SupportService(SupportTools tools, LlmProvider llm, OrderService orders, ObjectMapper mapper) {
        this.tools = tools;
        this.llm = llm;
        this.orders = orders;
        this.mapper = mapper;
    }

    public record ToolCall(String name, Map<String, Object> result) {}

    /** source is "LLM" or "FALLBACK"; a rule based answer is never labelled as a model's. */
    public record Answer(String answer, UUID order_id, String status, String delay_reason,
                         List<ToolCall> tool_calls, String source, String fallback_reason) {}

    public Answer ask(UUID requested, String question, AuthUser me) {
        Intent intent = Intent.of(question);
        boolean operations = intent == Intent.OPERATIONS && requested == null;
        if (operations && !me.isAdmin()) {
            return new Answer("Delivery statistics across orders are available to operations staff only.",
                    null, null, null, List.of(), "FALLBACK", "not_authorized");
        }
        UUID id = requested;
        if (id == null && !operations) {
            id = orders.list(me).stream().findFirst()
                    .orElseThrow(() -> ApiException.notFound("Order")).getId();
        }

        List<ToolCall> calls = new ArrayList<>();
        // For an order question this comes first: it enforces ownership and is the reference truth.
        String status = id == null ? null
                : (String) run(SupportTools.ORDER_DETAILS, Map.of(), id, me, calls).get("status");

        String reason = "llm_not_configured";
        String answer = null;
        if (llm.configured()) {
            try {
                String reply = converse(question, id, me, calls);
                if (Grounding.isGrounded(reply, status, mapper.writeValueAsString(calls))) {
                    answer = reply;
                    reason = null;
                } else {
                    log.warn("LLM reply rejected: {}", reply);
                    reason = "llm_reply_not_grounded";
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                reason = "llm_unavailable";
            } catch (Exception e) {
                log.warn("LLM unavailable: {}", e.getMessage());
                reason = "llm_unavailable";
            }
        }
        String source = answer == null ? "FALLBACK" : "LLM";
        if (answer == null) {
            answer = fallback(operations ? Intent.OPERATIONS : intent, id, status, me, calls);
        }
        String delay = calls.stream()
                .filter(c -> c.name().equals(SupportTools.DELAY))
                .map(c -> (String) c.result().get("delay_reason"))
                .filter(r -> r != null)
                .findFirst().orElse(null);
        return new Answer(answer, id, status, delay, calls, source, reason);
    }

    /** The tool calling loop: the model picks tools, the server authorizes and runs them. */
    private String converse(String question, UUID id, AuthUser me, List<ToolCall> calls) throws Exception {
        List<LlmProvider.ToolSpec> specs = tools.specs(me, id != null);
        List<Object> messages = new ArrayList<>();
        messages.add(Map.of("role", "system", "content", SYSTEM));
        messages.add(Map.of("role", "user", "content",
                id == null ? question : question + " (order_id: " + id + ")"));
        boolean usedTool = false;
        for (int turn = 0; turn < 5; turn++) {
            LlmProvider.Turn reply = llm.chat(messages, specs);
            if (reply.toolRequests().isEmpty()) {
                return usedTool ? reply.text() : null;
            }
            messages.add(reply.rawMessage());
            for (LlmProvider.ToolRequest request : reply.toolRequests()) {
                Map<String, Object> result;
                if (specs.stream().noneMatch(s -> s.name().equals(request.name()))) {
                    result = Map.of("error", "tool not allowed");
                } else {
                    try {
                        result = run(request.name(), request.arguments(), id, me, calls);
                        usedTool = true;
                    } catch (ApiException e) {
                        result = Map.of("error", e.getMessage());
                    }
                }
                Map<String, Object> message = new LinkedHashMap<>();
                message.put("role", "tool");
                message.put("tool_call_id", request.id());
                message.put("content", mapper.writeValueAsString(result));
                messages.add(message);
            }
        }
        return null;
    }

    private Map<String, Object> run(String tool, Map<?, ?> arguments, UUID id, AuthUser me,
                                    List<ToolCall> calls) {
        Map<String, Object> result = tools.call(tool, arguments, id, me);
        calls.add(new ToolCall(tool, result));
        return result;
    }

    private String fallback(Intent intent, UUID id, String status, AuthUser me, List<ToolCall> calls) {
        if (intent == Intent.OPERATIONS) {
            Map<String, Object> s = run(SupportTools.OPS_SUMMARY, Map.of(), null, me, calls);
            return "Delayed open orders: " + s.get("total_delayed_orders")
                    + ". By reason: " + s.get("delay_distribution") + ".";
        }
        String head = "Your order is " + status + ".";
        switch (intent) {
            case DELAY -> {
                Map<String, Object> d = run(SupportTools.DELAY, Map.of(), id, me, calls);
                return Boolean.TRUE.equals(d.get("delay_detected"))
                        ? head + " Likely reason: " + words(d.get("delay_reason")) + ". Evidence: "
                        + d.get("evidence") + "."
                        : head + " The timestamps show no delay beyond the normal time.";
            }
            case ARRIVAL -> {
                Object eta = run(SupportTools.ETA, Map.of(), id, me, calls).get("eta_minutes");
                return eta == null ? head + " A current arrival time is unavailable."
                        : head + " Estimated arrival in about " + eta + " minutes.";
            }
            case ASSIGNMENT -> {
                return head + (rider(calls) ? " A rider has been assigned." : " No rider is assigned yet.");
            }
            case LOCATION, RIDER_STILL -> {
                Map<String, Object> at = run(SupportTools.RIDER_LOCATION, Map.of(), id, me, calls);
                if (!Boolean.TRUE.equals(at.get("available"))) {
                    return head + " Current rider location is unavailable"
                            + (at.get("reason") != null ? ": " + at.get("reason") : "") + ".";
                }
                String position = " Your rider is at " + at.get("lat") + ", " + at.get("lng") + ".";
                return intent == Intent.LOCATION ? head + position
                        : head + position + " Last movement recorded at " + at.get("last_moved")
                        + "; the reason for waiting is not recorded.";
            }
            default -> {
                return head;
            }
        }
    }

    private static boolean rider(List<ToolCall> calls) {
        return calls.stream().anyMatch(c -> Boolean.TRUE.equals(c.result().get("rider_assigned")));
    }

    private static String words(Object category) {
        return String.valueOf(category).toLowerCase().replace('_', ' ');
    }
}
