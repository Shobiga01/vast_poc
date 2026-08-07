package com.adtech.poc.common.model.openrtb;

import java.util.List;

public record Video(List<String> mimes, int w, int h, int maxduration, int minduration, List<Integer> protocols) {}
