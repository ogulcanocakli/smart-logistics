package com.smartlogistics.security;

import com.smartlogistics.security.sample.DecoderOnlyConfig;
import com.smartlogistics.security.sample.SampleApp;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** smartlogistics.security.public-docs=true: yalnizca dokuman uclari kimliksiz acilir, API acilmaz. */
@SpringBootTest(classes = SampleApp.class, properties = "smartlogistics.security.public-docs=true")
@AutoConfigureMockMvc
@Import(DecoderOnlyConfig.class)
class PublicDocsTest {

    @Autowired MockMvc mvc;

    @Test
    void docsPathsAreNotAuthenticatedButTheApiStillIs() throws Exception {
        int docs = mvc.perform(get("/v3/api-docs")).andReturn().getResponse().getStatus();
        int api = mvc.perform(get("/sample/products")).andReturn().getResponse().getStatus();

        assertThat(docs).as("docs path must not be 401").isNotEqualTo(401);
        assertThat(api).isEqualTo(401);
    }
}
