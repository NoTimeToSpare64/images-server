package com.example.imageserver.config;

import jakarta.validation.MessageInterpolator;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.validation.MessageInterpolatorFactory;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

import java.util.Locale;

/**
 * Makes Bean Validation messages always English.
 *
 * <p>Hibernate Validator localizes its built-in messages ("must not be blank", ...) using the
 * locale Spring passes in: the request locale, or the JVM default outside a request.
 * {@code spring.web.locale-resolver: fixed} already pins the request locale to English, but the
 * JVM default may be another language (e.g. Dutch). This wraps the interpolator so it ignores the
 * passed-in locale and always uses {@link Locale#ENGLISH}.</p>
 */
@Configuration
public class ValidationConfig {

    @Bean
    static BeanPostProcessor englishValidationMessages(ApplicationContext applicationContext) {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessBeforeInitialization(Object bean, String beanName) {
                if (bean instanceof LocalValidatorFactoryBean factory) {
                    MessageInterpolator delegate = new MessageInterpolatorFactory(applicationContext).getObject();
                    factory.setMessageInterpolator(new FixedLocaleMessageInterpolator(delegate, Locale.ENGLISH));
                }
                return bean;
            }
        };
    }

    /** Always interpolates in the given locale, whatever locale the caller asks for. */
    record FixedLocaleMessageInterpolator(MessageInterpolator delegate, Locale locale) implements MessageInterpolator {

        @Override
        public String interpolate(String messageTemplate, Context context) {
            return delegate.interpolate(messageTemplate, context, locale);
        }

        @Override
        public String interpolate(String messageTemplate, Context context, Locale ignored) {
            return delegate.interpolate(messageTemplate, context, locale);
        }
    }
}
