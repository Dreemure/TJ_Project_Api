package com.tjxt.tjgateway.Config;

import com.tjxt.tjcommon.Autoconfigure.Security.MtlsSecurityAutoConfiguration;
import com.tjxt.tjcommon.Security.CertificateRevocationChecker;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ReactiveWebApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class MtlsSecurityAutoConfigurationTest {

    @Test
    void registersCrlCheckerWithoutServletOnClasspath() {
        new ReactiveWebApplicationContextRunner()
                .withClassLoader(new FilteredClassLoader("jakarta.servlet"))
                .withConfiguration(AutoConfigurations.of(MtlsSecurityAutoConfiguration.class))
                .withPropertyValues("tj.mtls.enabled=true")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(CertificateRevocationChecker.class);
                    assertThat(context).doesNotHaveBean("mtlsCallerVerificationFilter");
                });
    }
}
