package com.adtech.poc.common.model.openrtb;

import java.util.List;
import java.util.Map;

public record BidRequest(String id, List<Imp> imp, Map<String, Object> ext) {}
