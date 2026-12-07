package com.furnistore.tenant;

import com.furnistore.commons.test.FurniStoreKafka;
import com.furnistore.tenant.support.AbstractTenantServiceIT;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.AlterConfigOp;
import org.apache.kafka.clients.admin.ConfigEntry;
import org.apache.kafka.common.config.ConfigResource;
import org.apache.kafka.common.config.TopicConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.core.KafkaAdmin;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tenant, settings, branch and location are state topics: compacted, also when the topic already existed
 * with the delete policy (installs from before Step 4). Access changes keep the delete policy.
 */
class TopicConfigurationIT extends AbstractTenantServiceIT {

    private static final List<String> STATE_TOPICS = List.of("furnistore.tenant.tenant.v1",
            "furnistore.tenant.settings.v1", "furnistore.tenant.branch.v1", "furnistore.tenant.location.v1");
    private static final String ACCESS_TOPIC = "furnistore.tenant.access.v1";

    @Autowired
    private KafkaAdmin kafkaAdmin;

    private static String cleanupPolicy(Admin admin, String topic) throws Exception {
        ConfigResource resource = new ConfigResource(ConfigResource.Type.TOPIC, topic);
        return admin.describeConfigs(List.of(resource)).all().get().get(resource)
                .get(TopicConfig.CLEANUP_POLICY_CONFIG).value();
    }

    @Test
    void shouldCompactStateTopicsOnly() throws Exception {
        try (Admin admin = Admin.create(Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, FurniStoreKafka.bootstrapServers()))) {
            for (String topic : STATE_TOPICS) {
                assertThat(cleanupPolicy(admin, topic)).as(topic).isEqualTo(TopicConfig.CLEANUP_POLICY_COMPACT);
            }
            assertThat(cleanupPolicy(admin, ACCESS_TOPIC)).isEqualTo(TopicConfig.CLEANUP_POLICY_DELETE);
        }
    }

    @Test
    void shouldSwitchAnExistingStateTopicToCompaction() throws Exception {
        String topic = STATE_TOPICS.getFirst();
        try (Admin admin = Admin.create(Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, FurniStoreKafka.bootstrapServers()))) {
            ConfigResource resource = new ConfigResource(ConfigResource.Type.TOPIC, topic);
            admin.incrementalAlterConfigs(Map.of(resource, List.of(new AlterConfigOp(
                    new ConfigEntry(TopicConfig.CLEANUP_POLICY_CONFIG, TopicConfig.CLEANUP_POLICY_DELETE),
                    AlterConfigOp.OpType.SET)))).all().get();
            assertThat(cleanupPolicy(admin, topic)).isEqualTo(TopicConfig.CLEANUP_POLICY_DELETE);

            // What happens at the next start of tenant-service.
            kafkaAdmin.initialize();

            assertThat(cleanupPolicy(admin, topic)).isEqualTo(TopicConfig.CLEANUP_POLICY_COMPACT);
        }
    }
}
