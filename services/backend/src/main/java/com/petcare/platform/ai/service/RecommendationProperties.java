package com.petcare.platform.ai.service;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("app.ai.recommendation")
record RecommendationProperties(boolean adaptiveEnabled) {}
