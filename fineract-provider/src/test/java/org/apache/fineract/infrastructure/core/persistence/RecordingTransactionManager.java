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
package org.apache.fineract.infrastructure.core.persistence;

import org.springframework.aop.framework.ProxyFactory;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.SmartTransactionObject;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Test double that records the real transactions Spring opens, commits and rolls back, so a test can prove where a
 * transaction boundary sits. A participant's failure marks the outer transaction rollback-only, as with JPA.
 */
public final class RecordingTransactionManager extends AbstractPlatformTransactionManager {

    private int begun;
    private boolean committed;
    private boolean rolledBack;
    private boolean rollbackOnly;

    /** {@code target} behind a proxy that applies its {@code @Transactional} annotations with this manager. */
    public <T> T transactional(T target, Class<T> type) {
        var proxyFactory = new ProxyFactory(target);
        proxyFactory.addAdvice(new TransactionInterceptor(this, new AnnotationTransactionAttributeSource()));
        return type.cast(proxyFactory.getProxy());
    }

    public static boolean inTransaction() {
        return TransactionSynchronizationManager.isActualTransactionActive();
    }

    public int begun() {
        return begun;
    }

    public boolean committed() {
        return committed;
    }

    public boolean rolledBack() {
        return rolledBack;
    }

    @Override
    protected Object doGetTransaction() {
        return new SmartTransactionObject() {

            @Override
            public boolean isRollbackOnly() {
                return rollbackOnly;
            }

            @Override
            public void flush() {}
        };
    }

    @Override
    protected boolean isExistingTransaction(Object transaction) {
        return inTransaction();
    }

    @Override
    protected void doBegin(Object transaction, TransactionDefinition definition) {
        begun++;
        rollbackOnly = false;
    }

    @Override
    protected void doCommit(DefaultTransactionStatus status) {
        committed = true;
    }

    @Override
    protected void doRollback(DefaultTransactionStatus status) {
        rolledBack = true;
    }

    @Override
    protected void doSetRollbackOnly(DefaultTransactionStatus status) {
        rollbackOnly = true;
    }
}
