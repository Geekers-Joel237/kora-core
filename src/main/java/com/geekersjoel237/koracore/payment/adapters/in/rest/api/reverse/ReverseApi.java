package com.geekersjoel237.koracore.payment.adapters.in.rest.api.reverse;

import com.geekersjoel237.koracore.payment.adapters.in.rest.api.shared.TransactionResponse;
import com.geekersjoel237.koracore.shared.adapters.in.rest.CorrelationId;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;

import static com.geekersjoel237.koracore.shared.adapters.in.rest.ApiSchemas.BEARER_AUTH;
import static com.geekersjoel237.koracore.shared.adapters.in.rest.ApiSchemas.JSON;
import static com.geekersjoel237.koracore.shared.adapters.in.rest.ApiSchemas.PROBLEM_JSON;
import static com.geekersjoel237.koracore.shared.adapters.in.rest.ApiSchemas.PROBLEM_REF;

@Tag(name = "Admin")
@RequestMapping("/admin/payments")
@SecurityRequirement(name = BEARER_AUTH)
public interface ReverseApi {

    @Operation(summary = "Reverse a payment — release an authorized one at the provider, or compensate a posted one (admin only)")
    @ApiResponse(responseCode = "200", description = "Reversal recorded; state UNKNOWN when the provider did not answer the release",
            content = @Content(mediaType = JSON, schema = @Schema(implementation = TransactionResponse.class)))
    @ApiResponse(responseCode = "400", description = "Request validation failed, or a reversal without a reason",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    @ApiResponse(responseCode = "401", description = "Missing or invalid token (UNAUTHENTICATED)",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    @ApiResponse(responseCode = "403", description = "The token's role does not grant operator actions",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    @ApiResponse(responseCode = "404", description = "The transaction does not exist",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    @ApiResponse(responseCode = "409", description = "A command with this correlation id was already received",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    @ApiResponse(responseCode = "422", description = "The transaction's state does not allow a reversal, or the funds it would take back are held",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    @ApiResponse(responseCode = "502", description = "The provider refused to release the authorization",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    @ApiResponse(responseCode = "503", description = "Concurrent updates exhausted the retries; nothing was refused",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(ref = PROBLEM_REF)))
    @PostMapping("/{txId}/reverse")
    ResponseEntity<TransactionResponse> reverse(
            @PathVariable("txId") String txId,
            @Parameter(hidden = true) @AuthenticationPrincipal String operatorId,
            @RequestBody @Valid ReverseRequest request,
            @RequestHeader(name = CorrelationId.HEADER, required = false)
            String correlationId);
}
