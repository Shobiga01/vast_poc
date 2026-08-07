package com.adtech.poc.common.model.context;


public record ContentContext(String contentId, String contentTitle, String contentSeries, String contentSeason,
                              String contentEpisode, String contentGenre, String rating, String language,
                              String channelName, String networkName, String contentLivestream,
                              String contentProducerName) {}
