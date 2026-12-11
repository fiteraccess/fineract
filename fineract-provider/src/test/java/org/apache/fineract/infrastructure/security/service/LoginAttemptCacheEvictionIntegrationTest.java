/**
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements. See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership. The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License. You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied. See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package org.apache.fineract.infrastructure.security.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import org.apache.fineract.infrastructure.configuration.domain.ConfigurationDomainService;
import org.apache.fineract.infrastructure.core.domain.FineractPlatformTenant;
import org.apache.fineract.infrastructure.core.service.ThreadLocalContextUtil;
import org.apache.fineract.organisation.office.domain.Office;
import org.apache.fineract.useradministration.domain.AppUser;
import org.apache.fineract.useradministration.domain.AppUserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.event.AuthenticationFailureBadCredentialsEvent;
import org.springframework.security.authentication.event.AuthenticationSuccessEvent;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

/**
 * Runs {@link LoginAttemptEventListener} in a real Spring context with caching enabled, so the {@code @CacheEvict}
 * annotations on {@link AppUserCacheEvictor} go through Spring's caching proxy exactly as in the application, and the
 * events arrive through Spring's event multicaster rather than direct method calls.
 */
@SpringJUnitConfig(LoginAttemptCacheEvictionIntegrationTest.Config.class)
class LoginAttemptCacheEvictionIntegrationTest {

    // Mocked authentication: any credential works, so generate one instead of hard-coding it.
    private static final String CREDENTIAL = UUID.randomUUID().toString();

    private static final String USERS = "users";
    private static final String USERS_BY_USERNAME = "usersByUsername";

    // Deliberately not a @Configuration: the shared test context scans this package and must not pick it up.
    @EnableCaching
    @Import({ LoginAttemptEventListener.class, AppUserCacheEvictor.class })
    static class Config {

        @Bean
        CacheManager cacheManager() {
            return new ConcurrentMapCacheManager(USERS, USERS_BY_USERNAME);
        }

        @Bean
        ConfigurationDomainService configurationDomainService() {
            return mock(ConfigurationDomainService.class);
        }

        @Bean
        AppUserRepository appUserRepository() {
            return mock(AppUserRepository.class);
        }
    }

    @Autowired
    private ApplicationEventPublisher publisher;
    @Autowired
    private CacheManager cacheManager;
    @Autowired
    private AppUserCacheEvictor evictor;
    @Autowired
    private ConfigurationDomainService configurationDomainService;
    @Autowired
    private AppUserRepository appUserRepository;

    @BeforeEach
    void fillCaches() {
        ThreadLocalContextUtil
                .setTenant(FineractPlatformTenant.builder().id(1L).tenantIdentifier("default").name("default").timezoneId("UTC").build());
        reset(configurationDomainService, appUserRepository);
        cacheManager.getCache(USERS).put("office", "cached user list");
        cacheManager.getCache(USERS_BY_USERNAME).put("default-mifosubu", "cached user");
    }

    @AfterEach
    void clearTenant() {
        ThreadLocalContextUtil.reset();
    }

    @Test
    void evictorIsACachingProxy() {
        assertNotNull(evictor);
        assertTrue(AopUtils.isAopProxy(evictor), "@CacheEvict only works when the bean is proxied");
    }

    @Test
    void failedLoginThatChangesTheUserClearsBothCaches() {
        when(configurationDomainService.isMaxLoginRetriesEnabled()).thenReturn(true);
        when(configurationDomainService.retrieveMaxLoginRetries()).thenReturn(3);
        final AppUser user = user("mifos");
        user.updateLoginRetryLimitEnabled(true);
        when(appUserRepository.findAppUserByName("mifos")).thenReturn(user);

        publisher.publishEvent(new AuthenticationFailureBadCredentialsEvent(new UsernamePasswordAuthenticationToken("mifos", CREDENTIAL),
                new BadCredentialsException("bad")));

        assertEquals(1, user.getFailedLoginAttempts());
        assertNull(cacheManager.getCache(USERS).get("office"));
        assertNull(cacheManager.getCache(USERS_BY_USERNAME).get("default-mifosubu"));
    }

    @Test
    void successfulLoginAfterFailuresClearsBothCaches() {
        final AppUser user = user("mifos");
        user.updateLoginRetryLimitEnabled(true);
        user.registerFailedLoginAttempt(10);

        publisher.publishEvent(
                new AuthenticationSuccessEvent(new UsernamePasswordAuthenticationToken(user, CREDENTIAL, user.getAuthorities())));

        assertEquals(0, user.getFailedLoginAttempts());
        assertNull(cacheManager.getCache(USERS).get("office"));
        assertNull(cacheManager.getCache(USERS_BY_USERNAME).get("default-mifosubu"));
    }

    @Test
    void failedLoginThatChangesNothingKeepsTheCaches() {
        when(configurationDomainService.isMaxLoginRetriesEnabled()).thenReturn(false);

        publisher.publishEvent(new AuthenticationFailureBadCredentialsEvent(new UsernamePasswordAuthenticationToken("mifos", CREDENTIAL),
                new BadCredentialsException("bad")));

        assertNotNull(cacheManager.getCache(USERS).get("office"));
        assertNotNull(cacheManager.getCache(USERS_BY_USERNAME).get("default-mifosubu"));
    }

    private static AppUser user(final String username) {
        final User springUser = new User(username, CREDENTIAL, true, true, true, true,
                List.of(new SimpleGrantedAuthority("ALL_FUNCTIONS")));
        return new AppUser(mock(Office.class), springUser, new HashSet<>(), "user@example.com", "First", "Last", null, false, false);
    }
}
