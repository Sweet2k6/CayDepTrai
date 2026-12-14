package com.vietgo.config;

import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.thymeleaf.spring6.view.ThymeleafViewResolver;

/**
 * Mo hinh PRG (POST/Redirect/GET): moi POST thanh cong tra ve "redirect:/..." .
 * Mac dinh Spring tra 302 (tuong thich HTTP/1.0); tat che do do de tra HTTP 303 See Other,
 * dung ngu nghia "ket qua o URL khac, hay GET URL do" -> trinh duyet khong gui lai POST khi F5.
 */
@Configuration
public class WebConfig {

    @Bean
    public static BeanPostProcessor seeOtherRedirects() {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) throws BeansException {
                if (bean instanceof ThymeleafViewResolver resolver) {
                    resolver.setRedirectHttp10Compatible(false);
                }
                return bean;
            }
        };
    }
}
