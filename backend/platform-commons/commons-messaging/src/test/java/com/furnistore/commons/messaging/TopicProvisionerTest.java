package com.furnistore.commons.messaging;

import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaAdmin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TopicProvisionerTest {

    @Test
    void shouldRetryUntilKafkaAcceptsTheTopicsThenStop() {
        KafkaAdmin admin = mock(KafkaAdmin.class);
        when(admin.initialize())
                .thenThrow(new IllegalStateException("Could not configure topics"))
                .thenReturn(true);
        TopicProvisioner provisioner = new TopicProvisioner(admin);

        provisioner.provision();
        assertThat(provisioner.isProvisioned()).isFalse();
        provisioner.provision();
        assertThat(provisioner.isProvisioned()).isTrue();
        provisioner.provision();

        verify(admin, times(2)).initialize();
    }

    @Test
    void shouldDoNothingWithoutKafkaAdmin() {
        TopicProvisioner provisioner = new TopicProvisioner(null);
        provisioner.provision();
        assertThat(provisioner.isProvisioned()).isFalse();
    }
}
