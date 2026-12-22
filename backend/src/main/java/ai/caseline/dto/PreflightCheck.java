package ai.caseline.dto;

import ai.caseline.enums.PreflightStatus;

public record PreflightCheck(String name, PreflightStatus status, String message) {
}
