package com.example.shoestore.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Document(collection = "orders")
public class Order {

    @Id
    private String id;

    private String orderCode;

    @Indexed
    private String userId;

    private String customerName;

    private String customerPhone;

    private String shippingAddress;

    private String note;

    private String paymentMethod; // "COD" hoặc "BANK_TRANSFER"

    private PaymentStatus paymentStatus;

    private Long paymentTransactionId;

    private LocalDateTime paidAt;

    @Builder.Default
    private OrderStatus status = OrderStatus.PENDING;

    @Builder.Default
    private List<OrderItem> items = new ArrayList<>();

    private double totalAmount;

    @Builder.Default
    private LocalDateTime createdAt = LocalDateTime.now();

    private LocalDateTime updatedAt;

    @Builder.Default
    private List<OrderStatusHistory> statusHistory = new ArrayList<>();

    /**
     * Tổng số lượng sản phẩm (đôi giày) trong đơn hàng
     */
    public int getTotalQuantity() {
        if (items == null) {
            return 0;
        }
        return items.stream()
                .mapToInt(OrderItem::getQuantity)
                .sum();
    }

    /**
     * Kiểm tra xem đơn hàng có thể hủy được hay không (chỉ hủy được khi còn PENDING)
     */
    public boolean canCancel() {
        return OrderStatus.PENDING.equals(this.status) && !isPaymentPaid();
    }

    public boolean isPaymentPending() {
        return "BANK_TRANSFER".equals(paymentMethod) && PaymentStatus.PENDING.equals(paymentStatus);
    }

    public boolean isPaymentPaid() {
        return PaymentStatus.PAID.equals(paymentStatus);
    }

    /**
     * Trả về bước tiến trình hiện tại của đơn hàng (1..4), hoặc -1 nếu đã hủy.
     */
    public int getProgressStep() {
        if (this.status == null) {
            return 1;
        }
        return switch (this.status) {
            case PENDING -> 1;
            case CONFIRMED -> 2;
            case SHIPPING -> 3;
            case DELIVERED -> 4;
            case CANCELLED -> -1;
        };
    }

    /**
     * Lấy thời điểm đạt tới một trạng thái cụ thể (phục vụ hiển thị timeline theo dõi).
     * Với dữ liệu cũ chưa có statusHistory, fallback createdAt cho trạng thái PENDING.
     */
    public LocalDateTime getTimestampForStatus(OrderStatus targetStatus) {
        if (targetStatus == null) {
            return null;
        }
        if (statusHistory != null) {
            for (OrderStatusHistory entry : statusHistory) {
                if (targetStatus.equals(entry.getStatus()) && entry.getChangedAt() != null) {
                    return entry.getChangedAt();
                }
            }
        }
        if (targetStatus == OrderStatus.PENDING) {
            return createdAt;
        }
        if (targetStatus == this.status && updatedAt != null) {
            return updatedAt;
        }
        return null;
    }

    public LocalDateTime getPendingAt() {
        return getTimestampForStatus(OrderStatus.PENDING);
    }

    public LocalDateTime getConfirmedAt() {
        return getTimestampForStatus(OrderStatus.CONFIRMED);
    }

    public LocalDateTime getShippingAt() {
        return getTimestampForStatus(OrderStatus.SHIPPING);
    }

    public LocalDateTime getDeliveredAt() {
        return getTimestampForStatus(OrderStatus.DELIVERED);
    }

    public LocalDateTime getCancelledAt() {
        return getTimestampForStatus(OrderStatus.CANCELLED);
    }

    /**
     * Ghi nhận một mốc thay đổi trạng thái vào lịch sử đơn hàng.
     */
    public void addStatusHistory(OrderStatus newStatus, String historyNote) {
        if (this.statusHistory == null) {
            this.statusHistory = new ArrayList<>();
        }
        LocalDateTime now = LocalDateTime.now();
        this.updatedAt = now;
        this.statusHistory.add(OrderStatusHistory.builder()
                .status(newStatus)
                .changedAt(now)
                .note(historyNote)
                .build());
    }
}
