
package tomato_live.order.controller;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import tomato_live.order.entity.CustomerOrder;
import tomato_live.order.service.OrderService;
import tomato_live.user.entity.AppUser;
import tomato_live.user.entity.Role;
import tomato_live.user.repository.UserRepository;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final OrderService orderService;
    private final UserRepository userRepository;

    public OrderController(
            OrderService orderService,
            UserRepository userRepository) {
        this.orderService = orderService;
        this.userRepository = userRepository;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CustomerOrder createOrder(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestBody CustomerOrder order,
            Authentication authentication) {

        AppUser user = getCurrentUser(authentication);

        if (user.getRole() != Role.CUSTOMER) {
            throw new IllegalArgumentException(
                    "Only customers can create orders");
        }

        return orderService.createOrder(
                order,
                idempotencyKey,
                user.getId().toString()
        );
    }

    @GetMapping("/{id}")
    public CustomerOrder getOrder(
            @PathVariable UUID id,
            Authentication authentication) {

        AppUser user = getCurrentUser(authentication);

        if (user.getRole() == Role.ADMIN) {
            return orderService.getOrderById(id);
        }

        if (user.getRole() != Role.CUSTOMER) {
            throw new IllegalArgumentException(
                    "This endpoint is only available to customers");
        }

        return orderService.getOrderById(
                id,
                user.getId().toString()
        );
    }

    @GetMapping
    public List<CustomerOrder> getCustomerOrders(
            Authentication authentication) {

        AppUser user = getCurrentUser(authentication);

        if (user.getRole() == Role.ADMIN) {
            return orderService.getAllOrders();
        }

        if (user.getRole() != Role.CUSTOMER) {
            throw new IllegalArgumentException(
                    "This endpoint is only available to customers");
        }

        return orderService.getCustomerOrders(
                user.getId().toString()
        );
    }

    private AppUser getCurrentUser(Authentication authentication) {

        if (authentication == null) {
            throw new IllegalArgumentException(
                    "Authentication is required");
        }

        return userRepository.findByEmail(authentication.getName())
                .orElseThrow(() ->
                        new IllegalArgumentException("User not found"));
    }
}
