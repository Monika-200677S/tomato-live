package tomato_live.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import tomato_live.tracking.TrackingService;

@Configuration
public class RedisConfig {

    @Bean
    public RedisMessageListenerContainer orderUpdates(RedisConnectionFactory factory,
                                                      TrackingService tracking) {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(factory);
        container.addMessageListener(tracking, new ChannelTopic(TrackingService.CHANNEL));
        return container;
    }
}
