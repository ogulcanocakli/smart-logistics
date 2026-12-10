package com.smartlogistics.security.testing;

import com.smartlogistics.security.RequiresPermission;
import org.springframework.context.ApplicationContext;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * REST + YETKI SOZLESMESI. Servisin /api/** altindaki her endpoint'ini "METHOD yol -> gereken izin" olarak listeler ve
 * {@code src/test/resources/contracts/rest.txt} altin dosyasiyla karsilastirir.
 * <ul>
 *   <li>Yeni/kaldirilan/yeniden adlandirilan endpoint ya da DEGISEN izin testi kirar: degisiklik bilincli olmalidir (kod incelemesinde
 *       altin dosya farki gorunur). Boylece izin matrisi testindeki elle listeye eklenmeyi unutulan endpoint de yakalanir.</li>
 *   <li>Altin dosyayi yeniden uretmek icin: {@code -Dcontracts.update=true}.</li>
 * </ul>
 */
public final class RestContract {

    private static final boolean UPDATE = Boolean.getBoolean("contracts.update");

    private RestContract() {
    }

    public static List<String> describe(ApplicationContext context) {
        TreeSet<String> lines = new TreeSet<>();
        for (RequestMappingHandlerMapping mapping : context.getBeansOfType(RequestMappingHandlerMapping.class).values()) {
            for (Map.Entry<RequestMappingInfo, HandlerMethod> entry : mapping.getHandlerMethods().entrySet()) {
                HandlerMethod handler = entry.getValue();
                RequestMappingInfo info = entry.getKey();
                var patterns = info.getPathPatternsCondition() == null ? java.util.Set.<String>of()
                        : info.getPathPatternsCondition().getPatternValues();
                var methods = info.getMethodsCondition().getMethods();
                for (String pattern : patterns) {
                    if (!pattern.startsWith("/api/")) {
                        continue;
                    }
                    String verbs = methods.isEmpty() ? "ANY" : String.join("|", methods.stream().map(Enum::name).sorted().toList());
                    lines.add(verbs + " " + pattern + " -> " + permission(handler));
                }
            }
        }
        return new ArrayList<>(lines);
    }

    private static String permission(HandlerMethod handler) {
        RequiresPermission rp = AnnotatedElementUtils.findMergedAnnotation(handler.getMethod(), RequiresPermission.class);
        if (rp == null) {
            rp = AnnotatedElementUtils.findMergedAnnotation(handler.getBeanType(), RequiresPermission.class);
        }
        if (rp != null) {
            return rp.value();
        }
        PreAuthorize pre = AnnotatedElementUtils.findMergedAnnotation(handler.getMethod(), PreAuthorize.class);
        if (pre == null) {
            pre = AnnotatedElementUtils.findMergedAnnotation(handler.getBeanType(), PreAuthorize.class);
        }
        return pre != null ? "preAuthorize(" + pre.value() + ")" : "(none: public or filter-level)";
    }

    /** @throws AssertionError altin dosyayla uyusmazlik varsa */
    public static void verify(ApplicationContext context) throws IOException {
        String actual = String.join("\n", describe(context)) + "\n";
        Path golden = Path.of("src/test/resources/contracts/rest.txt");
        if (UPDATE) {
            Files.createDirectories(golden.getParent());
            Files.writeString(golden, actual, StandardCharsets.UTF_8);
        }
        String expected;
        try (InputStream in = RestContract.class.getClassLoader().getResourceAsStream("contracts/rest.txt")) {
            if (in == null && !UPDATE) {
                throw new AssertionError("Missing golden file src/test/resources/contracts/rest.txt. "
                        + "Generate it with -Dcontracts.update=true. Current contract:\n" + actual);
            }
            expected = in == null ? actual : new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        if (!UPDATE && !expected.equals(actual)) {
            throw new AssertionError("""
                    The REST/permission contract changed (src/test/resources/contracts/rest.txt).
                    A new, removed or renamed endpoint, or a different required permission, must be intentional:
                    review the diff, add the endpoint to the permission-matrix test, then regenerate with -Dcontracts.update=true.
                    --- expected
                    %s--- actual
                    %s""".formatted(expected, actual));
        }
    }
}
