package app.neartalk.relay;

import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

import java.util.List;
import java.util.Map;

/** Validates browser Origin header during WSS handshake while permitting native mobile clients without Origin. */
@Component
public class OriginHandshakeInterceptor implements HandshakeInterceptor {
    private final RelayProperties props;

    public OriginHandshakeInterceptor(RelayProperties props) {
        this.props = props;
    }

    @Override
    public boolean beforeHandshake(
            ServerHttpRequest request,
            ServerHttpResponse response,
            WebSocketHandler wsHandler,
            Map<String, Object> attributes
    ) {
        List<String> origins = request.getHeaders().getOrigin() != null
                ? List.of(request.getHeaders().getOrigin())
                : List.of();
        if (origins.isEmpty()) {
            // Native Android OkHttp client does not send an Origin header.
            return true;
        }
        String origin = origins.get(0);
        if (isOriginAllowed(origin)) {
            return true;
        }
        response.setStatusCode(HttpStatus.FORBIDDEN);
        return false;
    }

    @Override
    public void afterHandshake(
            ServerHttpRequest request,
            ServerHttpResponse response,
            WebSocketHandler wsHandler,
            Exception exception
    ) {
    }

    boolean isOriginAllowed(String origin) {
        if (origin == null || origin.isBlank()) return true;
        for (String allowed : props.getAllowedOrigins()) {
            if (allowed.equalsIgnoreCase(origin)) {
                return true;
            }
        }
        // Allow localhost/127.0.0.1 ephemeral ports during local integration tests.
        return origin.matches("^http://(127\\.0\\.0\\.1|localhost):\\d+$");
    }
}
