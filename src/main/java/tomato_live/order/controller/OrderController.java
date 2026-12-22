
package tomato_live.order.controller;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import tomato_live.order.entity.CustomerOrder;
import tomato_live.order.entity.OrderStatus;
import tomato_live.order.service.OrderService;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CustomerOrder createOrder(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestBody CustomerOrder order) {
        return orderService.createOrder(order, idempotencyKey);
    }

    @GetMapping("/{id}")
    public CustomerOrder getOrder(@PathVariable UUID id) {
        return orderService.getOrderById(id);
    }

    @GetMapping
    public List<CustomerOrder> getAllOrders() {
        return orderService.getAllOrders();
    }

    @PostMapping("/{id}/status")
    public CustomerOrder updateStatus(
            @PathVariable UUID id,
            @RequestParam OrderStatus status) {
        return orderService.updateStatus(id, status);
    }
}
