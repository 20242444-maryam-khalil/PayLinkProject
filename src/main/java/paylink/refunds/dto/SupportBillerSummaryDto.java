package paylink.refunds.dto;

public record SupportBillerSummaryDto(
    String billerCode, String billerName, String billerAccountRef, boolean active) {}
