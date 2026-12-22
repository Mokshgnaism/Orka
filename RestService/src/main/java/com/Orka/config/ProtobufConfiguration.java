package com.Orka.config;

import org.springframework.boot.http.converter.autoconfigure.ServerHttpMessageConvertersCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.http.converter.protobuf.ProtobufJsonFormatHttpMessageConverter;

import java.util.List;

@Configuration
public class ProtobufConfiguration {

    @Bean
    ServerHttpMessageConvertersCustomizer protobufCustomizer() {

        ProtobufJsonFormatHttpMessageConverter json = new ProtobufJsonFormatHttpMessageConverter();
        // Its own first choice is binary, which is what a program that does not say what it accepts would get.
        json.setSupportedMediaTypes(List.of(MediaType.APPLICATION_JSON, new MediaType("application", "*+json")));
        return converters -> converters.addCustomConverter(json);
    }

}
