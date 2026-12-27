package tomato_live.support;

import io.swagger.v3.oas.annotations.Operation;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import tomato_live.auth.AuthUser;
import tomato_live.common.ApiException;
import tomato_live.common.Bodies;
import tomato_live.order.OrderService;

import java.util.Map;
import java.util.UUID;

@RestController
public class SupportController {

    private final SupportService support;
    private final OrderService orders;
    private final OperationsService operations;

    public SupportController(SupportService support, OrderService orders,
                             OperationsService operations) {
        this.support = support;
        this.orders = orders;
        this.operations = operations;
    }

    @Operation(summary = "Ask where an order is or why it is late",
            description = "Body: {\"question\":\"where is my order?\",\"order_id\":\"<uuid, optional>\"}")
    @PostMapping("/api/support/ask")
    public SupportService.Answer ask(@RequestBody Map<String, Object> body,
                                     @AuthenticationPrincipal AuthUser me) {
        String question = Bodies.text(body, "question", "message");
        if (question == null || question.length() > 500) {
            throw ApiException.badRequest("question is required (max 500 characters)");
        }
        String orderId = Bodies.text(body, "order_id", "orderId");
        return support.ask(orderId == null ? null : Bodies.uuid(orderId, "order_id"), question, me);
    }

    @Operation(summary = "Delay statistics and reasons (admin)")
    @GetMapping("/api/ops/delays")
    public OperationsService.Summary delays() {
        return operations.summary();
    }

    @Operation(summary = "Delay analysis for one order")
    @GetMapping("/api/orders/{id}/delay")
    public DelayClassifier.Delay delay(@PathVariable UUID id, @AuthenticationPrincipal AuthUser me) {
        return operations.classify(orders.getVisible(id, me));
    }
}
