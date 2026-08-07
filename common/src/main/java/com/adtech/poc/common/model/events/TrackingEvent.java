package com.adtech.poc.common.model.events;


public record TrackingEvent(String requestId, String publisherId, String adId, String eventType, long timestamp) {}
