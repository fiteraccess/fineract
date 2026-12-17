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
package org.apache.fineract.integrationtests.client.feign.tests;

import static org.apache.fineract.client.feign.util.FeignCalls.fail;
import static org.apache.fineract.client.feign.util.FeignCalls.ok;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.apache.fineract.client.feign.FineractFeignClient;
import org.apache.fineract.client.models.PostRolesRequest;
import org.apache.fineract.client.models.PostUsersRequest;
import org.apache.fineract.client.models.PutRolesRoleIdPermissionsRequest;
import org.apache.fineract.integrationtests.client.FeignIntegrationTest;
import org.apache.fineract.integrationtests.client.feign.helpers.FeignOfficeHelper;
import org.apache.fineract.integrationtests.client.feign.helpers.FeignUserHelper;
import org.apache.fineract.integrationtests.common.FineractFeignClientHelper;
import org.apache.fineract.integrationtests.common.TestPasswordGenerator;
import org.apache.fineract.integrationtests.common.Utils;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * {@code GET /users/{userId}} only returns users in the caller's office subtree and never deleted users. The office and
 * deleted filters are applied in the lookup query itself, so this checks them against a real database.
 */
public class FeignAppUserRetrieveHierarchyTest extends FeignIntegrationTest {

    private static final LocalDate OPENING_DATE = LocalDate.of(2020, 1, 1);

    private final String password = String.valueOf(TestPasswordGenerator.generate());
    private Long roleId;
    private Long officeAUserId;
    private Long officeBUserId;
    private FineractFeignClient officeAClient;

    @BeforeAll
    void createUsersInSiblingOffices() {
        final FeignOfficeHelper officeHelper = new FeignOfficeHelper(fineractClient());
        final Long officeA = officeHelper.createOffice(OPENING_DATE).getResourceId();
        final Long officeB = officeHelper.createOffice(OPENING_DATE).getResourceId();

        roleId = ok(() -> fineractClient().roles()
                .createRole(new PostRolesRequest().name(Utils.uniqueRandomStringGenerator("Role_", 6)).description("read users")))
                .getResourceId();
        ok(() -> fineractClient().roles().updateRolePermissions(roleId,
                new PutRolesRoleIdPermissionsRequest().permissions(Map.of("READ_USER", true))));

        final String officeAUsername = Utils.uniqueRandomStringGenerator("UserA", 6);
        createUser(officeAUsername, officeA);
        officeAUserId = createUser(Utils.uniqueRandomStringGenerator("PeerA", 6), officeA);
        officeBUserId = createUser(Utils.uniqueRandomStringGenerator("UserB", 6), officeB);
        officeAClient = FineractFeignClientHelper.createNewFineractFeignClient(officeAUsername, password);
    }

    @Test
    void branchUserReadsOtherUsersInOwnOffice() {
        assertEquals(officeAUserId, ok(() -> officeAClient.users().retrieveOneUser(officeAUserId)).getId());
    }

    @Test
    void branchUserCannotReadUserInSiblingOffice() {
        assertEquals(404, fail(() -> officeAClient.users().retrieveOneUser(officeBUserId)).getStatus());
    }

    @Test
    void headOfficeUserReadsUsersInAnyOffice() {
        assertEquals(officeBUserId, ok(() -> fineractClient().users().retrieveOneUser(officeBUserId)).getId());
    }

    @Test
    void deletedUserIsNotFound() {
        final Long deletedUserId = createUser(Utils.uniqueRandomStringGenerator("UserDel", 6),
                new FeignOfficeHelper(fineractClient()).createOffice(OPENING_DATE).getResourceId());
        FeignUserHelper.deleteUser(deletedUserId);

        assertEquals(404, fail(() -> fineractClient().users().retrieveOneUser(deletedUserId)).getStatus());
    }

    private Long createUser(final String username, final Long officeId) {
        return FeignUserHelper.createUser(new PostUsersRequest().username(username).firstname(Utils.randomFirstNameGenerator())
                .lastname(Utils.randomLastNameGenerator()).email("whatever@mifos.org").password(password).repeatPassword(password)
                .sendPasswordToEmail(false).roles(List.of(roleId)).officeId(officeId)).getResourceId();
    }
}
