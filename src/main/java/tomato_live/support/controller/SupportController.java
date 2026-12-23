
package tomato_live.support.controller;

import org.springframework.web.bind.annotation.*;
import tomato_live.support.service.SupportService;

@RestController
@RequestMapping("/api/support")
public class SupportController {

    private final SupportService supportService;

    public SupportController(SupportService supportService) {
        this.supportService = supportService;
    }

    @PostMapping("/ask")
    public SupportResponse ask(
            @RequestBody SupportRequest request) {

        if (request.orderId() == null
                || request.question() == null
                || request.question().isBlank()) {
            throw new IllegalArgumentException(
                    "Order ID and question are required");
        }

        return supportService.answer(
                request.orderId(),
                request.question()
        );
    }

    public record SupportRequest(
            String orderId,
            String question
    ) {}

    public record SupportResponse(
            String answer,
            String orderStatus,
            String delayReason
    ) {}
}
