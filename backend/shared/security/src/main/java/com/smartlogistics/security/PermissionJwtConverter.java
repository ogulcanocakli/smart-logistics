package com.smartlogistics.security;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.util.LinkedHashSet;
import java.util.Set;

/** "permissions" claim'ini yetkilere (hasAuthority) ve "roles" claim'ini ROLE_ yetkilerine cevirir. */
public class PermissionJwtConverter implements Converter<Jwt, AbstractAuthenticationToken> {

    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        AuthenticatedUser user = CurrentUser.from(jwt);
        Set<GrantedAuthority> authorities = new LinkedHashSet<>();
        user.permissions().forEach(p -> authorities.add(new SimpleGrantedAuthority(p)));
        user.roles().forEach(r -> authorities.add(new SimpleGrantedAuthority("ROLE_" + r)));
        return new JwtAuthenticationToken(jwt, authorities, jwt.getSubject());
    }
}
