package com.smartlogistics.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * {@link RequiresPermission} kontrolunu, istek govdesi/yol parametresi COZULMEDEN ONCE yapar.
 *
 * <p>Neden: {@code @PreAuthorize} bir AOP kontroludur ve controller argumanlari (@Valid govde, UUID yol parametresi)
 * cozulduktan SONRA calisir. Yalnizca ona guvenilirse, yetkisiz ama kimligi dogrulanmis bir kullanici gecersiz govdeyle
 * 403 yerine 400 (ve dogrulama ayrintilari) alir. Bu interceptor handler secildikten hemen sonra, argumanlardan once
 * calisir. Metot duzeyi guvenlik ikinci katman olarak yerinde kalir (derinlemesine savunma).
 */
public class PermissionCheckInterceptor implements HandlerInterceptor {

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod method)) {
            return true;
        }
        RequiresPermission required = AnnotatedElementUtils.findMergedAnnotation(method.getMethod(),
                RequiresPermission.class);
        if (required == null) {
            required = AnnotatedElementUtils.findMergedAnnotation(method.getBeanType(), RequiresPermission.class);
        }
        if (required == null) {
            return true; // permitAll / isAuthenticated gibi ifadeler metot guvenligine birakilir
        }
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        String permission = required.value();
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken
                || auth.getAuthorities().stream().noneMatch(a -> permission.equals(a.getAuthority()))) {
            throw new AccessDeniedException("Missing permission " + permission);
        }
        return true;
    }
}
