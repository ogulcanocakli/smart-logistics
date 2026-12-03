package com.smartlogistics.order.presentation.request;

import jakarta.validation.constraints.Size;

public record CancelOrderRequest(@Size(max = 255) String reason) {
}
