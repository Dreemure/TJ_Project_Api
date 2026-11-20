package com.tjxt.tjcommon.Autoconfigure.Security;

import com.tjxt.tjcommon.Security.CertificateRevocationChecker;
import com.tjxt.tjcommon.Security.MtlsCallerVerificationFilter;
import com.tjxt.tjcommon.Security.MtlsSecurityProperties;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.io.ResourceLoader;

@AutoConfiguration
@EnableConfigurationProperties(MtlsSecurityProperties.class)
public class MtlsSecurityAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public CertificateRevocationChecker certificateRevocationChecker(
            MtlsSecurityProperties properties, ResourceLoader resourceLoader) {
        return new CertificateRevocationChecker(properties, resourceLoader);
    }

    // Keep Servlet types out of the outer configuration's bean signatures for WebFlux.
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    @ConditionalOnProperty(name = "tj.mtls.enabled", havingValue = "true")
    static class ServletMtlsConfiguration {

        @Bean
        FilterRegistrationBean<MtlsCallerVerificationFilter> mtlsCallerVerificationFilter(
                MtlsSecurityProperties properties,
                CertificateRevocationChecker revocationChecker) {
            FilterRegistrationBean<MtlsCallerVerificationFilter> registration =
                    new FilterRegistrationBean<>(new MtlsCallerVerificationFilter(properties, revocationChecker));
            registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 20);
            registration.setName("mtlsCallerVerificationFilter");
            return registration;
        }
    }
}
