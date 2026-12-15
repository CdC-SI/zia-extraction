package zas.admin.zia.extraction.service;

import io.micrometer.observation.ObservationRegistry;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.api.Advisor;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

@Configuration
class AiClientConfiguration {

    private static final String OPENAI_API_VERSION_PATH = "/v1";

    @Bean("visionChatClient")
    ChatClient visionChatClient(
            @Value("${zia.internal.vision.base-url}") String baseUrl,
            @Value("${zia.internal.vision.model}") String model,
            @Value("${zia.internal.api-key}") String apiKey,
            @Value("${zia.internal.vision.max-tokens:32768}") int maxTokens,
            @Value("${zia.internal.prompt-size-logging.enabled:false}") boolean promptSizeLogging,
            @Value("${zia.vision.max-concurrent-calls:8}") int maxConcurrentCalls,
            ObservationRegistry observationRegistry) {
        OpenAiChatOptions options = OpenAiChatOptions.builder()
                .baseUrl(toOpenAiSdkBaseUrl(baseUrl))
                .apiKey(apiKey)
                .model(model)
                // Reasoning and answer together: stops a generation that loops instead of running to the
                // context limit (a page needs ~1,000 tokens). A capped answer fails in FinishReasonAdvisor.
                .maxTokens(maxTokens)
                .build();
        OpenAiChatModel chatModel = OpenAiChatModel.builder()
                .options(options)
                .observationRegistry(observationRegistry)
                .build();
        return ChatClient.builder(chatModel, observationRegistry, null, null)
                .defaultAdvisors(advisors(promptSizeLogging,
                        new ConcurrencyLimitAdvisor("VisionConcurrencyLimit", maxConcurrentCalls)))
                .build();
    }

    static List<Advisor> advisors(boolean promptSizeLogging, ConcurrencyLimitAdvisor concurrencyLimit) {
        List<Advisor> advisors = new java.util.ArrayList<>(
                List.of(new ToolCallLimitAdvisor(), concurrencyLimit, new FinishReasonAdvisor()));
        if (promptSizeLogging) {
            advisors.add(new PromptSizeLoggingAdvisor());
        }
        return advisors;
    }

    /**
     * Configured base URLs are host roots (e.g. {@code http://host:port}); the OpenAI SDK expects
     * the URL to include the API version segment, as it only appends {@code /chat/completions}.
     */
    static String toOpenAiSdkBaseUrl(String baseUrl) {
        String trimmed = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        return trimmed.endsWith(OPENAI_API_VERSION_PATH) ? trimmed : trimmed + OPENAI_API_VERSION_PATH;
    }
}
