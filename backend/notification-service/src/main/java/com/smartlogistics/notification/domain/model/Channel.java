package com.smartlogistics.notification.domain.model;

public enum Channel {
    /** RabbitMQ kuyrugu uzerinden e-posta adaptorune gider. */
    EMAIL,
    /** Uygulama ici gelen kutusu: satir kendisi bildirimdir, kuyruk/adaptor gerekmez. */
    IN_APP
}
