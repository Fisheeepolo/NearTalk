package app.neartalk.relay;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;
import org.springframework.web.socket.server.standard.ServletServerContainerFactoryBean;

import java.util.ArrayList;
import java.util.List;

@Configuration
@EnableWebSocket
public class WebConfig implements WebSocketConfigurer, WebMvcConfigurer {
    private final RelayWebSocketHandler relayHandler;
    private final OriginHandshakeInterceptor originInterceptor;
    private final RelayProperties props;

    public WebConfig(
            RelayWebSocketHandler relayHandler,
            OriginHandshakeInterceptor originInterceptor,
            RelayProperties props
    ) {
        this.relayHandler = relayHandler;
        this.originInterceptor = originInterceptor;
        this.props = props;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(relayHandler, "/v1/relay")
                .addInterceptors(originInterceptor)
                .setAllowedOriginPatterns("*");
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        List<String> patterns = new ArrayList<>(props.getAllowedOrigins());
        patterns.add("http://127.0.0.1:*");
        patterns.add("http://localhost:*");
        registry.addMapping("/v1/**")
                .allowedOriginPatterns(patterns.toArray(String[]::new))
                .allowedMethods("GET", "POST", "OPTIONS")
                .allowedHeaders("Content-Type", "Authorization", "X-NearTalk-Mode")
                .maxAge(600);
    }

    @Bean
    public ServletServerContainerFactoryBean createWebSocketContainer() {
        ServletServerContainerFactoryBean container = new ServletServerContainerFactoryBean();
        container.setMaxTextMessageBufferSize(4096);
        container.setMaxBinaryMessageBufferSize(4096);
        return container;
    }
}
