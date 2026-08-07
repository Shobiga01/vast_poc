package com.adtech.poc.common.model.events;

import com.adtech.poc.common.model.context.AppContext;
import com.adtech.poc.common.model.context.ClientContext;
import com.adtech.poc.common.model.context.ContentContext;
import com.adtech.poc.common.model.context.ContextualSignals;
import com.adtech.poc.common.model.context.DeviceContext;
import com.adtech.poc.common.model.context.PrivacyContext;

import java.util.List;

public record ReconciledEvent(String requestId, int requestedSlots, int filledSlots, List<String> dspsUsed,
                               long impressionsConfirmed, String status, long timestamp,
                               ContentContext content, AppContext app, DeviceContext device,
                               PrivacyContext privacy, ClientContext client, ContextualSignals contextual) {}
