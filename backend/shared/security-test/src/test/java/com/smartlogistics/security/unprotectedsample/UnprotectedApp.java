package com.smartlogistics.security.unprotectedsample;

import com.smartlogistics.security.sample.DecoderOnlyConfig;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Import;

@SpringBootApplication
@Import(DecoderOnlyConfig.class)
public class UnprotectedApp {
}
