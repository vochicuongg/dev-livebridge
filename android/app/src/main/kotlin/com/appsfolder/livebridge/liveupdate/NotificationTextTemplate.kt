package com.kakao.taxi.liveupdate

internal fun renderNotificationTemplate(template: String?, title: String, text: String, app: String): String? =
    NotificationTextFilters.renderTemplate(template, title, text, app)
