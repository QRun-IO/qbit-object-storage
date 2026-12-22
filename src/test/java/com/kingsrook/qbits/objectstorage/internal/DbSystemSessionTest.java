/*
 * Copyright (c) 2021-2025 Kingsrook, LLC
 * SPDX-License-Identifier: Apache-2.0
 */

/*
 * QQQ - Low-code Application Framework for Engineers.
 * Copyright (C) 2021-2025.  Kingsrook, LLC
 * 651 N Broad St Ste 205 # 6917 | Middletown DE 19709 | United States
 * contact@kingsrook.com
 * https://github.com/Kingsrook/
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.kingsrook.qbits.objectstorage.internal;


import java.io.Serializable;
import java.util.List;
import com.kingsrook.qbits.objectstorage.ObjectStorageQBitConfig;
import com.kingsrook.qbits.objectstorage.api.StorageCaller;
import com.kingsrook.qbits.objectstorage.model.ObjectStorageTables;
import com.kingsrook.qbits.objectstorage.permissions.ObjectStoragePermissions;
import com.kingsrook.qbits.objectstorage.testsupport.StorageTestSupport;
import com.kingsrook.qqq.backend.core.actions.tables.DeleteAction;
import com.kingsrook.qqq.backend.core.actions.tables.InsertAction;
import com.kingsrook.qqq.backend.core.actions.tables.UpdateAction;
import com.kingsrook.qqq.backend.core.context.QContext;
import com.kingsrook.qqq.backend.core.exceptions.QException;
import com.kingsrook.qqq.backend.core.exceptions.QPermissionDeniedException;
import com.kingsrook.qqq.backend.core.model.actions.tables.delete.DeleteInput;
import com.kingsrook.qqq.backend.core.model.actions.tables.insert.InsertInput;
import com.kingsrook.qqq.backend.core.model.actions.tables.query.QQueryFilter;
import com.kingsrook.qqq.backend.core.model.actions.tables.update.UpdateInput;
import com.kingsrook.qqq.backend.core.model.data.QRecord;
import com.kingsrook.qqq.backend.core.model.metadata.QInstance;
import com.kingsrook.qqq.backend.core.model.metadata.security.QSecurityKeyType;
import com.kingsrook.qqq.backend.core.model.session.QSession;
import com.kingsrook.qqq.backend.core.model.session.QSystemUserSession;
import com.kingsrook.qqq.backend.core.model.session.QUser;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;


/*******************************************************************************
 ** Db.asSystem runs work as the core system user. Token-based authentication
 ** modules (OAuth2, Auth0) accept a QSystemUserSession without a token and
 ** reject any other tokenless session, so the class matters, not just the
 ** permissions. The system session is not what lets the service write its own
 ** tables, though: each Db write carries core's per-call permission bypass, and
 ** a write that does not is refused to every session.
 *******************************************************************************/
class DbSystemSessionTest
{
   private static final String REFUSAL = "This storage table changes only through storage actions.";



   /*******************************************************************************
    ** Reset the runtime and context after each test.
    *******************************************************************************/
   @AfterEach
   void tearDown()
   {
      StorageTestSupport.tearDown();
   }



   /*******************************************************************************
    ** The work sees a QSystemUserSession with every all-access key, and the
    ** caller's session is restored afterwards.
    *******************************************************************************/
   @Test
   void testAsSystemUsesCoreSystemUserSession() throws Exception
   {
      ObjectStorageQBitConfig config = new ObjectStorageQBitConfig().withBackendName(StorageTestSupport.MEMORY).withBucketScoping(false);
      StorageTestSupport.setUp(config, instance -> instance.addSecurityKeyType(new QSecurityKeyType().withName("tenant").withAllAccessKeyName("tenantAllAccess")));
      QSession caller = QContext.getQSession();

      QSession inside = Db.asSystem(QContext::getQSession);

      assertThat(inside).isInstanceOf(QSystemUserSession.class);
      assertThat(inside.hasPermission("anything")).isTrue();
      assertThat(inside.hasSecurityKeyValue("tenantAllAccess", true)).isTrue();
      assertThat(QContext.getQSession()).isSameAs(caller);
   }



   /*******************************************************************************
    ** A host that enforces permissions inside the core actions
    ** (QInstance.enforcePermissionsInCoreActions) still gets its operation log
    ** row, and the row names the person who acted: the caller is captured before
    ** the write moves to the system user. The other tables the service keeps
    ** (here the object index) are written, changed and removed the same way.
    *******************************************************************************/
   @Test
   void testServiceWritesItsOwnTablesWhenCoreActionsEnforcePermissions() throws Exception
   {
      enforcingInstance();

      QContext.setQSession(new QSession().withUser(new QUser().withIdReference("pat@example.com").withFullName("Pat Example")).withPermissions(ObjectStoragePermissions.WRITE));
      new OperationLog.Entry(StorageCaller.user(), "PUT", "files").key("stored/by/the/service").write();

      assertThat(operations()).as("the operation log row of a stored object").singleElement().satisfies(row ->
      {
         assertThat(row.getValueString("objectKey")).isEqualTo("stored/by/the/service");
         assertThat(row.getValueString("actor")).as("the person who acted, not the system user that wrote the row").isEqualTo("pat@example.com");
      });
      assertThat(OperationLog.failedWriteCount()).isZero();

      Serializable id = Db.asSystem(() -> Db.insert(ObjectStorageTables.OBJECT, new QRecord().withValue("objectKey", "a/b.txt").withValue("size", 1L))).getValue("id");
      Db.asSystem(() -> Db.update(ObjectStorageTables.OBJECT, List.of(new QRecord().withValue("id", id).withValue("size", 2L))));
      assertThat(Db.asSystem(() -> Db.first(ObjectStorageTables.OBJECT, "id", id)).getValueLong("size")).isEqualTo(2L);
      Db.asSystem(() ->
      {
         Db.delete(ObjectStorageTables.OBJECT, List.of(id));
         return (null);
      });
      assertThat(Db.asSystem(() -> Db.query(ObjectStorageTables.OBJECT))).isEmpty();
   }



   /*******************************************************************************
    ** Being the system user is not enough to write the operation log. Server code
    ** outside the service's Db (a host, another qbit) that runs as the core system
    ** user is refused the insert, the update and the delete, also when it borrows
    ** Db.asSystem for its session.
    *******************************************************************************/
   @Test
   void testSystemSessionOutsideTheServiceCannotWriteTheOperationLog() throws Exception
   {
      QInstance instance = enforcingInstance();
      new OperationLog.Entry(StorageCaller.user(), "PUT", "files").key("the/audited/key").write();
      Serializable id = operations().get(0).getValue("id");

      QContext.setQSession(new QSystemUserSession(instance));
      assertRefused("insert as the system user", () -> new InsertAction().execute(new InsertInput(ObjectStorageTables.OPERATION).withRecords(List.of(new QRecord().withValue("action", "PUT")))));
      assertRefused("update as the system user", () -> new UpdateAction().execute(new UpdateInput(ObjectStorageTables.OPERATION).withRecords(List.of(new QRecord().withValue("id", id).withValue("actor", "nobody")))));
      assertRefused("delete as the system user", () -> new DeleteAction().execute(new DeleteInput(ObjectStorageTables.OPERATION).withPrimaryKey(id)));

      QContext.setQSession(new QSession());
      assertRefused("insert inside Db.asSystem, not through Db", () -> Db.asSystem(() -> new InsertAction().execute(new InsertInput(ObjectStorageTables.OPERATION).withRecords(List.of(new QRecord().withValue("action", "PUT"))))));
      assertRefused("update inside Db.asSystem, not through Db", () -> Db.asSystem(() -> new UpdateAction().execute(new UpdateInput(ObjectStorageTables.OPERATION).withRecords(List.of(new QRecord().withValue("id", id).withValue("actor", "nobody"))))));
      assertRefused("delete inside Db.asSystem, not through Db", () -> Db.asSystem(() -> new DeleteAction().execute(new DeleteInput(ObjectStorageTables.OPERATION).withPrimaryKey(id))));

      assertUnchanged();
   }



   /*******************************************************************************
    ** An operation row is not updated or deleted by an update or delete action
    ** that does not carry the bypass, whoever asks: a person, the storage
    ** administrator or the system user, by key or by filter.
    *******************************************************************************/
   @Test
   void testOperationRowIsNeverUpdatedOrDeletedWithoutTheBypass() throws Exception
   {
      QInstance instance = enforcingInstance();
      new OperationLog.Entry(StorageCaller.user(), "PUT", "files").key("the/audited/key").write();
      Serializable id = operations().get(0).getValue("id");

      List<QSession> sessions = List.of(new QSession(), new QSession().withPermissions(ObjectStoragePermissions.ADMIN), new QSystemUserSession(instance));
      for(QSession session : sessions)
      {
         QContext.setQSession(session);
         String who = session.getClass().getSimpleName() + (session.hasPermission(ObjectStoragePermissions.ADMIN) ? " (admin)" : "");
         assertRefused("update by " + who, () -> new UpdateAction().execute(new UpdateInput(ObjectStorageTables.OPERATION).withRecords(List.of(new QRecord().withValue("id", id).withValue("result", "FAILED")))));
         assertRefused("delete by key by " + who, () -> new DeleteAction().execute(new DeleteInput(ObjectStorageTables.OPERATION).withPrimaryKey(id)));
         assertRefused("delete by filter by " + who, () -> new DeleteAction().execute(new DeleteInput(ObjectStorageTables.OPERATION).withQueryFilter(new QQueryFilter(Db.eq("action", "PUT")))));
      }

      assertUnchanged();
   }



   /*******************************************************************************
    ** An instance that enforces permissions inside the core actions.
    *******************************************************************************/
   private static QInstance enforcingInstance() throws QException
   {
      ObjectStorageQBitConfig config = new ObjectStorageQBitConfig().withBackendName(StorageTestSupport.MEMORY).withBucketScoping(false);
      return (StorageTestSupport.setUp(config, instance -> instance.setEnforcePermissionsInCoreActions(true)));
   }



   /*******************************************************************************
    ** The operation log, read by the service.
    *******************************************************************************/
   private static List<QRecord> operations() throws QException
   {
      return (Db.asSystem(() -> Db.query(ObjectStorageTables.OPERATION)));
   }



   /*******************************************************************************
    ** The qbit's checker refused the write.
    *******************************************************************************/
   private static void assertRefused(String what, ThrowingCallable write)
   {
      assertThatThrownBy(write).as(what).isInstanceOf(QPermissionDeniedException.class).hasMessage(REFUSAL);
   }



   /*******************************************************************************
    ** The one row the service wrote is still there, as it was written.
    *******************************************************************************/
   private static void assertUnchanged() throws QException
   {
      assertThat(operations()).singleElement().satisfies(row ->
      {
         assertThat(row.getValueString("objectKey")).isEqualTo("the/audited/key");
         assertThat(row.getValueString("result")).isEqualTo("OK");
         assertThat(row.getValueString("actor")).isEqualTo("system (no user)");
      });
   }
}
