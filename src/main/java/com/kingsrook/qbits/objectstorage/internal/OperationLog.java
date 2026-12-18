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


import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import com.kingsrook.qbits.objectstorage.api.StorageCaller;
import com.kingsrook.qbits.objectstorage.model.ObjectStorageTables;
import com.kingsrook.qqq.backend.core.cluster.ClusterCaches;
import com.kingsrook.qqq.backend.core.exceptions.QException;
import com.kingsrook.qqq.backend.core.logging.QLogger;
import com.kingsrook.qqq.backend.core.model.data.QRecord;
import com.kingsrook.qqq.backend.core.utils.CollectionUtils;
import static com.kingsrook.qqq.backend.core.logging.LogUtils.logPair;


/*******************************************************************************
 ** Writes object_storage_operation: the storage audit log. Every write from
 ** every caller (UI action, app code, scheduled job) lands here. Presigned URLs
 ** are logged without the signature (key, method, expiry and issuer only),
 ** because the URL itself is a bearer token. A logging failure never fails the
 ** operation it describes, so it is reported three ways instead: an ERROR log
 ** line, the storage.operation_log.failed alert (StorageAlertSink, resolved by
 ** the next row written for that bucket), and failedWriteCount().
 *******************************************************************************/
public final class OperationLog
{
   private static final QLogger LOG = QLogger.getLogger(OperationLog.class);

   /** The alert raised (severity error, dedupe key "bucket:" + alias) when a row could not be written. */
   public static final String ALERT_TYPE = "storage.operation_log.failed";

   private static final AtomicLong FAILED_WRITES = new AtomicLong();

   private static final Set<String> UNRESOLVED = ClusterCaches.nodeLocal(ConcurrentHashMap.newKeySet(),
      "the buckets whose operation log alert this node raised and has not resolved (alert state, not cached data)");



   /*******************************************************************************
    ** Utility class.
    *******************************************************************************/
   private OperationLog()
   {
   }



   /*******************************************************************************
    ** One log entry under construction.
    *******************************************************************************/
   public static class Entry
   {
      private final StorageCaller caller;
      private final String        action;
      private final String        bucketAlias;
      private String              key;
      private String              destinationKey;
      private Long                bytes;
      private String              result = "OK";
      private String              errorMessage;
      private String              requestId;
      private String              detail;
      private String              processRunId;



      /*******************************************************************************
       ** Constructor.
       *******************************************************************************/
      public Entry(StorageCaller caller, String action, String bucketAlias)
      {
         this.caller = caller;
         this.action = action;
         this.bucketAlias = bucketAlias;
         this.processRunId = caller.getRunId();
      }



      /*******************************************************************************
       ** Set the key.
       *******************************************************************************/
      public Entry key(String key)
      {
         this.key = key;
         return (this);
      }



      /*******************************************************************************
       ** Set the destination key.
       *******************************************************************************/
      public Entry destination(String destinationKey)
      {
         this.destinationKey = destinationKey;
         return (this);
      }



      /*******************************************************************************
       ** Set the byte count.
       *******************************************************************************/
      public Entry bytes(Long bytes)
      {
         this.bytes = bytes;
         return (this);
      }



      /*******************************************************************************
       ** Set the provider request id.
       *******************************************************************************/
      public Entry requestId(String requestId)
      {
         this.requestId = requestId;
         return (this);
      }



      /*******************************************************************************
       ** Set the detail text.
       *******************************************************************************/
      public Entry detail(String detail)
      {
         this.detail = detail;
         return (this);
      }



      /*******************************************************************************
       ** Set the process run id (UI actions).
       *******************************************************************************/
      public Entry processRunId(String processRunId)
      {
         this.processRunId = processRunId;
         return (this);
      }



      /*******************************************************************************
       ** Mark failed.
       *******************************************************************************/
      public Entry failed(String errorMessage)
      {
         this.result = "FAILED";
         this.errorMessage = errorMessage;
         return (this);
      }



      /*******************************************************************************
       ** Mark skipped.
       *******************************************************************************/
      public Entry skipped(String reason)
      {
         this.result = "SKIPPED";
         this.errorMessage = reason;
         return (this);
      }



      /*******************************************************************************
       ** Write it.
       *******************************************************************************/
      public void write()
      {
         OperationLog.write(this);
      }
   }



   /*******************************************************************************
    ** How many operation log rows this node could not write since it started (or
    ** since the runtime was reset). The operations themselves were carried out, so
    ** anything above zero means storage changes that the audit log does not show.
    ** A host that has no alert sink reads this (a metrics gauge, a health check of
    ** its own) to alert on a missing audit row.
    *******************************************************************************/
   public static long failedWriteCount()
   {
      return (FAILED_WRITES.get());
   }



   /*******************************************************************************
    ** Forget the failures counted and the alerts raised (ObjectStorageRuntime.reset).
    *******************************************************************************/
   static void reset()
   {
      FAILED_WRITES.set(0);
      UNRESOLVED.clear();
   }



   /*******************************************************************************
    ** Insert the row (as the system user), never throwing.
    *******************************************************************************/
   private static void write(Entry e)
   {
      if(!Db.available(ObjectStorageTables.OPERATION))
      {
         LOG.info("Storage operation (no operation table in context)", logPair("action", e.action), logPair("bucket", e.bucketAlias), logPair("key", e.key), logPair("result", e.result));
         return;
      }
      try
      {
         Integer bucketId = ConfigSync.bucketId(e.bucketAlias);
         QRecord written = Db.asSystem(() -> Db.insert(ObjectStorageTables.OPERATION, new QRecord()
            .withValue("occurredAt", ObjectStorageRuntime.clock().instant())
            .withValue("actor", e.caller.describe())
            .withValue("action", e.action)
            .withValue("bucketId", bucketId)
            .withValue("bucketAlias", e.bucketAlias)
            .withValue("objectKey", e.key)
            .withValue("destinationKey", e.destinationKey)
            .withValue("bytes", e.bytes)
            .withValue("result", e.result)
            .withValue("errorMessage", e.errorMessage)
            .withValue("providerRequestId", e.requestId)
            .withValue("processRunId", e.processRunId)
            .withValue("detail", e.detail)));

         ////////////////////////////////////////////////////////////////////////////////
         // the insert action does not throw for a record it refused (a missing value, //
         // a value too long, a record lock): it hands the record back with its errors //
         ////////////////////////////////////////////////////////////////////////////////
         if(CollectionUtils.nullSafeHasContents(written.getErrors()))
         {
            throw (new QException("The operation log row was refused: " + written.getErrors()));
         }
         written(e);
      }
      catch(Exception ex)
      {
         failed(e, ex);
      }
   }



   /*******************************************************************************
    ** A row was written: resolve the alert of an earlier failure for its bucket.
    *******************************************************************************/
   private static void written(Entry e)
   {
      String dedupeKey = "bucket:" + e.bucketAlias;
      if(UNRESOLVED.remove(dedupeKey))
      {
         try
         {
            ObjectStorageRuntime.alertSink().resolve(ALERT_TYPE, dedupeKey);
         }
         catch(RuntimeException sinkFailure)
         {
            LOG.warn("Could not resolve the storage operation log alert", sinkFailure, logPair("bucket", e.bucketAlias));
         }
      }
   }



   /*******************************************************************************
    ** A row could not be written: the operation happened and the audit log does
    ** not show it. Say so where an operator sees it, without failing the operation.
    *******************************************************************************/
   private static void failed(Entry e, Exception cause)
   {
      long count = FAILED_WRITES.incrementAndGet();
      LOG.error("Could not write a storage operation log row: the operation is missing from the audit log", cause,
         logPair("action", e.action), logPair("bucket", e.bucketAlias), logPair("key", e.key), logPair("result", e.result), logPair("failedWriteCount", count));

      String dedupeKey = "bucket:" + e.bucketAlias;
      UNRESOLVED.add(dedupeKey);
      try
      {
         ObjectStorageRuntime.alertSink().raise(ALERT_TYPE, dedupeKey, "error", "A storage operation on " + e.bucketAlias + " was not recorded in the operation log",
            Map.of("bucket", String.valueOf(e.bucketAlias), "action", String.valueOf(e.action), "count", count));
      }
      catch(RuntimeException sinkFailure)
      {
         LOG.warn("Could not raise the storage operation log alert", sinkFailure, logPair("bucket", e.bucketAlias));
      }
   }
}
