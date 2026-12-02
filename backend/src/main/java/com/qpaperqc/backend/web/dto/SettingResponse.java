package com.qpaperqc.backend.web.dto;

import java.util.UUID;

public record SettingResponse(UUID settingMasterId, String settingKey, int versionNumber, String settingValue) {
}
