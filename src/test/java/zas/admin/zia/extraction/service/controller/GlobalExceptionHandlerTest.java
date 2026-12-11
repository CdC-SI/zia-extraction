package zas.admin.zia.extraction.service.controller;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.http.MockHttpInputMessage;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import zas.admin.zia.extraction.service.InvalidDocumentException;
import zas.admin.zia.extraction.service.dto.ErrorResponse;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(OutputCaptureExtension.class)
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void invalidDocument_returns400() {
        var response = handler.handleInvalidDocument(new InvalidDocumentException("Unknown extraction profile."));

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().message()).isEqualTo("Unknown extraction profile.");
    }

    @Test
    void missingParam_returns400WithParameterName() {
        var response = handler.handleMissingParam(
                new MissingServletRequestParameterException("Idempotency-Key", "String"));

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().message()).isEqualTo("Missing required parameter: Idempotency-Key");
    }

    @Test
    void maxUploadSize_onExtraction_returns413() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/zia-extraction/api/v1/extractions");

        var response = handler.handleMaxUploadSize(new MaxUploadSizeExceededException(1), request);

        assertThat(response.getStatusCode().value()).isEqualTo(413);
    }

    @Test
    void maxUploadSize_onOcr_returns413() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/zia-extraction/api/v1/ocr-jobs");

        var response = handler.handleMaxUploadSize(new MaxUploadSizeExceededException(1), request);

        assertThat(response.getStatusCode().value()).isEqualTo(413);
    }

    @Test
    void maxUploadSize_onOtherPath_returns400() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/zia-extraction/other");

        var response = handler.handleMaxUploadSize(new MaxUploadSizeExceededException(1), request);

        assertThat(response.getStatusCode().value()).isEqualTo(400);
    }

    @Test
    void messageNotReadable_returns400() {
        var response = handler.handleMessageNotReadable(
                new HttpMessageNotReadableException("bad body", new MockHttpInputMessage(new byte[0])));

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().message()).isEqualTo("Malformed or missing request body.");
    }

    @Test
    void mediaTypeNotSupported_returns415() {
        var response = handler.handleMediaTypeNotSupported(new HttpMediaTypeNotSupportedException("text/plain"));

        assertThat(response.getStatusCode().value()).isEqualTo(415);
    }

    @Test
    void accessDenied_returns403() {
        var response = handler.handleAccessDenied(new AccessDeniedException("denied"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().message()).isEqualTo("Access denied.");
    }

    @Test
    void generic_returns500AndLogsTheError(CapturedOutput output) {
        var response = handler.handleGeneric(new RuntimeException("boom"));

        assertThat(response.getStatusCode().value()).isEqualTo(500);
        assertThat(response.getBody()).isNotNull();
        ErrorResponse body = response.getBody();
        assertThat(body.message()).isEqualTo("An unexpected error occurred.");
        assertThat(output.getAll()).contains("Unexpected error").contains("RuntimeException: boom");
    }
}
