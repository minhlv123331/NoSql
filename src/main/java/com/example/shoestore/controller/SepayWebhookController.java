package com.example.shoestore.controller;

import com.example.shoestore.service.OrderService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

@RestController
@RequestMapping("/webhooks/sepay")
public class SepayWebhookController {

    private static final Logger logger = LoggerFactory.getLogger(SepayWebhookController.class);
    private static final Pattern ORDER_CODE_PATTERN = Pattern.compile("(?i)(?<![A-Z0-9])SP-?([A-F0-9]{8})(?![A-Z0-9])");

    private final OrderService orderService;

    @Value("${sepay.webhook.api-key:}")
    private String apiKey;

    @Value("${payment.bank.account:}")
    private String receivingAccount;

    public SepayWebhookController(OrderService orderService) {
        this.orderService = orderService;
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> receiveTransfer(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestBody SepayWebhookPayload payload) {

        logger.info(
                "Received SePay webhook: id={}, account={}, direction={}, amount={}, code={}",
                payload.id(),
                payload.accountNumber(),
                payload.transferType(),
                payload.transferAmount(),
                payload.code()
        );

        if (apiKey == null || apiKey.isBlank() || receivingAccount == null || receivingAccount.isBlank()) {
            return response(HttpStatus.SERVICE_UNAVAILABLE, false, "SePay webhook chưa được cấu hình.");
        }
        if (!hasValidApiKey(authorization)) {
            return response(HttpStatus.UNAUTHORIZED, false, "Webhook authentication failed.");
        }
        if (payload.id() == null || payload.transferAmount() == null
                || payload.transferAmount().signum() <= 0 || payload.transferType() == null) {
            return response(HttpStatus.BAD_REQUEST, false, "Invalid transaction payload.");
        }

        if (!"in".equalsIgnoreCase(payload.transferType())) {
            return ResponseEntity.ok(Map.of("success", true));
        }
        if (!normalizeAccount(payload.accountNumber()).equals(normalizeAccount(receivingAccount))) {
            logger.warn("Ignored SePay transaction {} for a different receiving account.", payload.id());
            return response(HttpStatus.UNPROCESSABLE_CONTENT, false, "Receiving account does not match.");
        }

        String transactionText = Stream.of(payload.code(), payload.content(), payload.description())
                .filter(value -> value != null && !value.isBlank())
                .reduce("", (left, right) -> left + " " + right);
        Matcher matcher = ORDER_CODE_PATTERN.matcher(transactionText);
        if (!matcher.find()) {
            logger.warn("Could not match SePay transaction {} to an order.", payload.id());
            return response(HttpStatus.UNPROCESSABLE_CONTENT, false, "No matching order code.");
        }

        String orderCode = "SP-" + matcher.group(1).toUpperCase();
        OrderService.PaymentConfirmationResult result = orderService.confirmBankTransfer(
                orderCode, payload.transferAmount(), payload.id());
        if (result == OrderService.PaymentConfirmationResult.UNMATCHED) {
            logger.warn("SePay transaction {} did not match a pending order or exact amount.", payload.id());
            return response(HttpStatus.UNPROCESSABLE_CONTENT, false, "No matching pending order and amount.");
        }

        logger.info("Confirmed SePay transaction {} for order {} ({}).", payload.id(), orderCode, result);
        return ResponseEntity.ok(Map.of("success", true));
    }

    private boolean hasValidApiKey(String authorization) {
        String prefix = "Apikey ";
        if (authorization == null || !authorization.regionMatches(true, 0, prefix, 0, prefix.length())) {
            return false;
        }
        byte[] expected = apiKey.getBytes(StandardCharsets.UTF_8);
        byte[] received = authorization.substring(prefix.length()).trim().getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(expected, received);
    }

    private String normalizeAccount(String account) {
        return account == null ? "" : account.replaceAll("\\D", "");
    }

    private ResponseEntity<Map<String, Object>> response(HttpStatus status, boolean success, String message) {
        return ResponseEntity.status(status).body(Map.of("success", success, "message", message));
    }
}
