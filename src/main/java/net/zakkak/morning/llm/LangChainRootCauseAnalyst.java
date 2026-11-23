package net.zakkak.morning.llm;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import dev.langchain4j.memory.chat.MessageWindowChatMemory;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.service.AiServices;
import dev.langchain4j.service.Result;
import io.quarkiverse.langchain4j.ModelName;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

/**
 * Builds {@link CiRootCauseAnalyst} per analysis on the named {@code deep} model (ADR-0006), with
 * that analysis's {@link CiTools} (research R9: tool allowlists are per section and per run).
 */
@ApplicationScoped
public class LangChainRootCauseAnalyst implements RootCauseAnalyst {

    private static final ObjectMapper JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    @Inject
    @ModelName("deep")
    ChatModel deep;

    @ConfigProperty(name = "quarkus.langchain4j.anthropic.deep.chat-model.model-name")
    String model;

    private volatile String preamble;

    @Override
    public Result<CiRootCauseVerdict> analyse(CiRootCauseInput input, CiTools tools) {
        CiRootCauseAnalyst analyst = AiServices.builder(CiRootCauseAnalyst.class)
                .chatModel(deep)
                // A fresh memory per analysis: without it, quarkus-langchain4j's default memory carries
                // earlier analyses into later calls (constitution II: each call is independent).
                .chatMemory(MessageWindowChatMemory.withMaxMessages(4 * ToolScope.CALLS_PER_ANALYSIS + 4))
                .tools(tools)
                // a backstop: CiTools already answers "budget exhausted" after 5 calls
                .maxSequentialToolsInvocations(ToolScope.CALLS_PER_ANALYSIS + 2)
                .build();
        return analyst.analyse(userMessage(input));
    }

    String userMessage(CiRootCauseInput input) {
        try {
            return preamble() + "\n" + JSON.writeValueAsString(input);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private String preamble() {
        String p = preamble;
        if (p == null) {
            try (InputStream in = getClass().getResourceAsStream("/prompts/ci-root-cause-user.txt")) {
                p = new String(in.readAllBytes(), StandardCharsets.UTF_8).strip();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            preamble = p;
        }
        return p;
    }

    @Override
    public String model() {
        return model;
    }
}
