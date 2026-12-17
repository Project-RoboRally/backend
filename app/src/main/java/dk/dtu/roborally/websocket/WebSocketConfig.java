package dk.dtu.roborally.websocket;

import dk.dtu.roborally.engine.services.SessionService;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

/**
 * STOMP-over-WebSocket setup for the real-time game API.
 * <p>
 * Clients connect to {@code /ws}, send actions to destinations prefixed with
 * {@code /app} (routed to {@code @MessageMapping} controllers), and subscribe
 * to {@code /game/...} destinations to receive broadcasts.
 *
 * @author Elias, Nicoleta, Sebastian
 */
@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

	// Server and client each send a heartbeat every 4 seconds, so the
	// frontend notices a dead connection within about 8 seconds.
	private static final long HEARTBEAT_MS = 4000;

	private final SessionService sessionService;
	private final TaskScheduler messageBrokerTaskScheduler;

	public WebSocketConfig(SessionService sessionService,
			@Lazy TaskScheduler messageBrokerTaskScheduler) {
		this.sessionService = sessionService;
		this.messageBrokerTaskScheduler = messageBrokerTaskScheduler;
	}

	@Override
	public void configureClientInboundChannel(
			ChannelRegistration registration) {
		registration.interceptors(new WebSocketLoginCheck(sessionService));
	}

	@Override
	public void registerStompEndpoints(StompEndpointRegistry registry) {
		// TODO: restrict allowed origins once the frontend's origin is known.
		registry.addEndpoint("/ws").setAllowedOriginPatterns("*").withSockJS();
	}

	@Override
	public void configureMessageBroker(MessageBrokerRegistry registry) {
		registry.setPreservePublishOrder(true);
		registry.enableSimpleBroker("/game")
				.setHeartbeatValue(new long[]{HEARTBEAT_MS, HEARTBEAT_MS})
				.setTaskScheduler(messageBrokerTaskScheduler);
		registry.setApplicationDestinationPrefixes("/app"); // Set the
															// application
															// destination
															// prefix to /app
	}
}
