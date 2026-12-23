
package tomato_live.support.service;

import org.springframework.stereotype.Service;
import tomato_live.order.entity.CustomerOrder;
import tomato_live.order.repository.OrderRepository;
import tomato_live.support.controller.SupportController.SupportResponse;

import java.util.UUID;

@Service
public class SupportService {

    private final OrderRepository orderRepository;

    public SupportService(OrderRepository orderRepository) {
        this.orderRepository = orderRepository;
    }

    public SupportResponse answer(String orderId, String question) {

        UUID id;

        try {
            id = UUID.fromString(orderId);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("Invalid order ID");
        }

        CustomerOrder order = orderRepository.findById(id)
                .orElseThrow(() ->
                        new IllegalArgumentException("Order not found"));

        String status = order.getStatus().name();
        String normalizedQuestion = question.toLowerCase();

        if (normalizedQuestion.contains("where")
                || normalizedQuestion.contains("location")
                || normalizedQuestion.contains("track")) {

            String answer;

            if (order.getRiderId() != null) {
                answer = "Your order is currently " + status
                        + ". A rider has been assigned.";
            } else {
                answer = "Your order is currently " + status
                        + ". No rider has been assigned yet.";
            }

            return new SupportResponse(answer, status, null);
        }

        if (normalizedQuestion.contains("late")
                || normalizedQuestion.contains("delay")
                || normalizedQuestion.contains("why")) {

            String reason;

            if (status.equals("PLACED")) {
                reason = "Payment or restaurant confirmation pending";
            } else if (status.equals("ACCEPTED")) {
                reason = "Restaurant is preparing your order";
            } else if (status.equals("READY")) {
                reason = "Waiting for rider pickup";
            } else if (status.equals("PICKED_UP")) {
                reason = "Rider is delivering your order";
            } else if (status.equals("DELIVERED")) {
                reason = "Order has already been delivered";
            } else if (status.equals("CANCELLED")) {
                reason = "Order has been cancelled";
            } else {
                reason = "Order status is unavailable";
            }

            return new SupportResponse(
                    "Current order status: " + status
                            + ". Possible delay reason: " + reason,
                    status,
                    reason
            );
        }

        return new SupportResponse(
                "I can help with your order location or delay. "
                        + "Please ask where your order is or why it is late.",
                status,
                null
        );
    }
}
