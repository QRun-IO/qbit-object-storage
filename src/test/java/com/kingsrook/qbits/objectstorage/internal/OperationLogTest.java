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


import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import com.kingsrook.qbits.objectstorage.ObjectStorageQBitConfig;
import com.kingsrook.qbits.objectstorage.api.StorageAlertSink;
import com.kingsrook.qbits.objectstorage.api.StorageCaller;
import com.kingsrook.qbits.objectstorage.model.ObjectStorageTables;
import com.kingsrook.qbits.objectstorage.testsupport.StorageTestSupport;
import com.kingsrook.qqq.backend.core.logging.CollectedLogMessage;
import com.kingsrook.qqq.backend.core.logging.QCollectingLogger;
import com.kingsrook.qqq.backend.core.logging.QLogger;
import com.kingsrook.qqq.backend.core.model.metadata.QInstance;
import org.apache.logging.log4j.Level;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;


/*******************************************************************************
 ** An operation log row that cannot be written does not fail the operation it
 ** describes, so an operator has to be able to see it: an ERROR log line, the
 ** storage.operation_log.failed alert and OperationLog.failedWriteCount().
 *******************************************************************************/
class OperationLogTest
{
   private final List<String> alerts = new ArrayList<>();



   /*******************************************************************************
    ** Reset the runtime, the context and the logger after each test.
    *******************************************************************************/
   @AfterEach
   void tearDown()
   {
      QLogger.deactivateCollectingLoggerForClass(OperationLog.class);
      StorageTestSupport.tearDown();
   }



   /*******************************************************************************
    ** A row the insert action refuses (it hands the record back with an error, it
    ** does not throw) and a row whose insert throws are both counted, logged at
    ** ERROR and raised as an alert; the caller is not failed. The next row written
    ** for the bucket resolves the alert and the count stays.
    *******************************************************************************/
   @Test
   void testFailedRowIsAnErrorAnAlertAndACount() throws Exception
   {
      QInstance instance = StorageTestSupport.setUp(new ObjectStorageQBitConfig().withBackendName(StorageTestSupport.MEMORY).withBucketScoping(false));
      ObjectStorageRuntime.setAlertSink(new StorageAlertSink()
      {
         /*******************************************************************************
          ** Record the alert.
          *******************************************************************************/
         @Override
         public void raise(String alertType, String dedupeKey, String severity, String message, Map<String, Object> details)
         {
            alerts.add("raise " + alertType + " " + dedupeKey + " " + severity + " count=" + details.get("count") + " action=" + details.get("action"));
         }



         /*******************************************************************************
          ** Record the resolution.
          *******************************************************************************/
         @Override
         public void resolve(String alertType, String dedupeKey)
         {
            alerts.add("resolve " + alertType + " " + dedupeKey);
         }
      });
      QCollectingLogger logger = QLogger.activateCollectingLoggerForClass(OperationLog.class);

      new OperationLog.Entry(StorageCaller.user(), "PUT", "files").key("a").write();
      assertThat(OperationLog.failedWriteCount()).isZero();
      assertThat(alerts).isEmpty();

      instance.getTable(ObjectStorageTables.OPERATION).getField("detail").setIsRequired(true);
      new OperationLog.Entry(StorageCaller.user(), "PUT", "files").key("refused").write();
      assertThat(OperationLog.failedWriteCount()).isEqualTo(1);
      assertThat(alerts).containsExactly("raise storage.operation_log.failed bucket:files error count=1 action=PUT");

      instance.getTable(ObjectStorageTables.OPERATION).getField("detail").setIsRequired(false);
      String backendName = instance.getTable(ObjectStorageTables.OPERATION).getBackendName();
      instance.getTable(ObjectStorageTables.OPERATION).setBackendName("no-such-backend");
      new OperationLog.Entry(StorageCaller.user(), "DELETE", "files").key("thrown").write();
      assertThat(OperationLog.failedWriteCount()).isEqualTo(2);
      assertThat(alerts).last().isEqualTo("raise storage.operation_log.failed bucket:files error count=2 action=DELETE");

      List<CollectedLogMessage> errors = logger.getCollectedMessages().stream().filter(message -> Level.ERROR.equals(message.getLevel())).toList();
      assertThat(errors).hasSize(2).allSatisfy(message -> assertThat(message.getMessage()).contains("Could not write a storage operation log row"));

      instance.getTable(ObjectStorageTables.OPERATION).setBackendName(backendName);
      new OperationLog.Entry(StorageCaller.user(), "PUT", "files").key("b").write();
      new OperationLog.Entry(StorageCaller.user(), "PUT", "files").key("c").write();
      assertThat(alerts).hasSize(3).last().isEqualTo("resolve storage.operation_log.failed bucket:files");
      assertThat(OperationLog.failedWriteCount()).as("the count is of this node since it started, a later row does not lower it").isEqualTo(2);
      assertThat(Db.asSystem(() -> Db.query(ObjectStorageTables.OPERATION))).extracting(row -> row.getValueString("objectKey")).containsExactly("a", "b", "c");
   }
}
