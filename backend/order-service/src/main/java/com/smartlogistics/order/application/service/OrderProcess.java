package com.smartlogistics.order.application.service;

import com.smartlogistics.order.domain.model.Order;
import com.smartlogistics.order.domain.model.SagaInstance;

/** Siparisin surec gorunumu: siparis (durum gecmisiyle) ve saga durumu. */
public record OrderProcess(Order order, SagaInstance saga) {
}
