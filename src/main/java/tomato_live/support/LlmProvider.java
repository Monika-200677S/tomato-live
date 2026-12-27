package tomato_live.support;

import java.util.List;
import java.util.Map;

/** One chat turn with tool support. Add another implementation for another vendor API. */
public interface LlmProvider {

    record ToolSpec(String name, String description, Map<String, Object> parameters) {}

    record ToolRequest(String id, String name, Map<?, ?> arguments) {}

    /** rawMessage is appended to the conversation before the tool results. */
    record Turn(String text, List<ToolRequest> toolRequests, Object rawMessage) {}

    boolean configured();

    Turn chat(List<Object> messages, List<ToolSpec> tools) throws Exception;
}
