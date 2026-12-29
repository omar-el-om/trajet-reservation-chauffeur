package fr.trajet.app;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

@Configuration
@EnableWebSocket
class WebConfig implements WebMvcConfigurer, WebSocketConfigurer {
    private final Settings settings;
    private final LiveSocket socket;

    WebConfig(Settings settings, LiveSocket socket) {
        this.settings = settings;
        this.socket = socket;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        // Toute origine : aucun cookie n'est utilisé, seul le jeton du premier message compte.
        registry.addHandler(socket, "/ws").setAllowedOriginPatterns("*");
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        if (!settings.allowedOrigins().isEmpty()) {
            registry.addMapping("/api/**")
                    .allowedOrigins(settings.allowedOrigins().toArray(String[]::new))
                    .allowedMethods("GET", "POST", "PUT");
        }
    }

    @Bean
    RedisMessageListenerContainer liveListener(RedisConnectionFactory connections, LiveEvents events) {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connections);
        container.addMessageListener(events, new ChannelTopic(LiveEvents.CHANNEL));
        return container;
    }
}
