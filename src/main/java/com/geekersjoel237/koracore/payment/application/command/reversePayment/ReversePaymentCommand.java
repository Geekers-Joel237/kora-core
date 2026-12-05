package com.geekersjoel237.koracore.payment.application.command.reversePayment;

import com.geekersjoel237.koracore.shared.application.cqrs.Command;
import com.geekersjoel237.koracore.shared.domain.vo.Id;

public record ReversePaymentCommand(
        Id transactionId,
        Id actorId,
        String reason,
        Id correlationId) implements Command<ReversePaymentResult> {
}
