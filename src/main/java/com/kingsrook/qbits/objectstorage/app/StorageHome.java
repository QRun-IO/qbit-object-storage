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

package com.kingsrook.qbits.objectstorage.app;


import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import com.kingsrook.qbits.objectstorage.model.ObjectStorageTables;
import com.kingsrook.qqq.backend.core.actions.tables.QueryAction;
import com.kingsrook.qqq.backend.core.exceptions.QException;
import com.kingsrook.qqq.backend.core.model.actions.tables.query.QCriteriaOperator;
import com.kingsrook.qqq.backend.core.model.actions.tables.query.QFilterCriteria;
import com.kingsrook.qqq.backend.core.model.actions.tables.query.QFilterOrderBy;
import com.kingsrook.qqq.backend.core.model.actions.tables.query.QQueryFilter;
import com.kingsrook.qqq.backend.core.model.actions.tables.query.QueryInput;
import com.kingsrook.qqq.backend.core.model.dashboard.widgets.TableData;
import com.kingsrook.qqq.backend.core.model.data.QRecord;
import com.kingsrook.qqq.backend.core.utils.ValueUtils;


/*******************************************************************************
 ** The Storage home: one typed table widget per section (setup, buckets, data
 ** health, recent changes, cache headers, usage trend, connections). It is the
 ** single place for storage data: every number comes from the bucket rows, the
 ** object index or the operation log, and every empty state says what is
 ** missing and why. Other apps link here; nothing is duplicated.
 *******************************************************************************/
public final class StorageHome
{
   private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'").withZone(ZoneOffset.UTC);

   private static final String LINK = "color:inherit;font-weight:600;text-decoration:underline;text-underline-offset:.2em;";

   /** Important capabilities whose absence or partial support is worth a note. */
   private static final Map<String, String> CHIP_NAMES = Map.of("VERSIONING", "versioning", "LIFECYCLE", "lifecycle", "OBJECT_LOCK", "object lock",
      "OBJECT_TAGGING", "tagging", "PRESIGNED_POST", "presigned POST", "CONDITIONAL_WRITE", "conditional writes");



   /*******************************************************************************
    ** Utility class.
    *******************************************************************************/
   private StorageHome()
   {
   }



   /*******************************************************************************
    ** Render one home widget, reading the current user's view of the tables (so
    ** per-bucket scoping applies). tablePathPrefix is the prefix of table and
    ** record links.
    *******************************************************************************/
   public static TableData render(String widgetName, String tablePathPrefix, Instant now) throws QException
   {
      return (switch(widgetName)
      {
         case StorageWidgets.SETUP_WIDGET -> setup(tablePathPrefix);
         case StorageWidgets.BUCKETS_WIDGET -> buckets(tablePathPrefix);
         case StorageWidgets.HEALTH_WIDGET -> health(tablePathPrefix);
         case StorageWidgets.RECENT_WIDGET -> recent(tablePathPrefix);
         case StorageWidgets.HEADERS_WIDGET -> headers(tablePathPrefix);
         case StorageWidgets.USAGE_WIDGET -> usage(now);
         case StorageWidgets.CONNECTIONS_WIDGET -> connections(tablePathPrefix, now);
         default -> throw (new QException("Unknown storage home widget: " + widgetName));
      });
   }



   /*******************************************************************************
    ** Query a table (empty list when the user cannot see it).
    *******************************************************************************/
   private static List<QRecord> query(String table, QQueryFilter filter) throws QException
   {
      return (new QueryAction().execute(new QueryInput(table).withFilter(filter)).getRecords());
   }



   /*******************************************************************************
    ** A table column; "html" cells carry links.
    *******************************************************************************/
   private static TableData.Column column(String type, String header, String accessor)
   {
      return (new TableData.Column(type, header, accessor, null, "left").withVerticalAlign("top"));
   }



   /*******************************************************************************
    ** A table without pagination controls and with an honest empty state.
    *******************************************************************************/
   private static TableData table(List<TableData.Column> columns, List<Map<String, Object>> rows, String empty)
   {
      return (new TableData(null, columns, rows)
         .withRowsPerPage(Math.max(20, rows.size()))
         .withHidePaginationDropdown(true)
         .withNoRowsFoundHTML(esc(empty)));
   }



   /*******************************************************************************
    ** A table row from alternating accessor / value arguments.
    *******************************************************************************/
   private static Map<String, Object> row(Object... keyValues)
   {
      Map<String, Object> row = new LinkedHashMap<>();
      for(int i = 0; i < keyValues.length; i += 2)
      {
         row.put((String) keyValues[i], keyValues[i + 1]);
      }
      return (row);
   }



   /*******************************************************************************
    ** 0. Setup: each configuration table, its state and the next step.
    *******************************************************************************/
   private static TableData setup(String prefix) throws QException
   {
      List<Map<String, Object>> rows = new ArrayList<>();
      for(StorageSetupStatus.Step step : StorageSetupStatus.load())
      {
         rows.add(row("item", anchor(prefix + "/" + step.table(), step.label()), "state", step.state(), "next", step.next()));
      }
      return (table(List.of(column("html", "Table", "item"), column("default", "State", "state"), column("default", "Next step", "next")), rows,
         "Nothing needs setting up."));
   }



   /*******************************************************************************
    ** 1. Buckets: one row per bucket, linking to its record.
    *******************************************************************************/
   private static TableData buckets(String prefix) throws QException
   {
      List<QRecord> connections = query(ObjectStorageTables.CONNECTION, new QQueryFilter());
      List<QRecord> buckets     = query(ObjectStorageTables.BUCKET, new QQueryFilter().withOrderBy(new QFilterOrderBy("alias")));
      List<QRecord> caps        = query(ObjectStorageTables.BUCKET_CAPABILITY, new QQueryFilter());
      Map<Object, String> connectionNames = new LinkedHashMap<>();
      connections.forEach(c -> connectionNames.put(c.getValue("id"), c.getValueString("name")));

      List<Map<String, Object>> rows = new ArrayList<>();
      for(QRecord bucket : buckets)
      {
         boolean      indexed = Boolean.TRUE.equals(bucket.getValueBoolean("indexed"));
         List<String> notes   = new ArrayList<>();
         for(QRecord cap : caps)
         {
            String  capability = cap.getValueString("capability");
            boolean relevant   = CHIP_NAMES.containsKey(capability) && (!"OBJECT_LOCK".equals(capability) || "BACKUP".equals(bucket.getValueString("role")));
            if(relevant && cap.getValueInteger("bucketId") != null && cap.getValueInteger("bucketId").equals(bucket.getValueInteger("id")))
            {
               String status = cap.getValueString("status");
               String name   = CHIP_NAMES.get(capability);
               if("UNSUPPORTED".equals(status))
               {
                  notes.add("no " + name);
               }
               else if("PARTIAL".equals(status))
               {
                  notes.add(name + " partial");
               }
               else if("NOT_PERMITTED".equals(status))
               {
                  notes.add(name + ": key not permitted");
               }
            }
         }
         if(bucket.getValueString("configDriftNote") != null)
         {
            notes.add("config drift");
         }
         rows.add(row("bucket", link(prefix, ObjectStorageTables.BUCKET, bucket.getValue("id"), bucket.getValueString("alias")),
            "role", bucket.getValueString("role"),
            "connection", connectionNames.getOrDefault(bucket.getValue("connectionId"), ""),
            "objects", indexed ? number(bucket.getValueLong("objectCount")) : "Not indexed",
            "size", indexed ? bytes(bucket.getValueLong("totalBytes")) : "Not indexed",
            "lastScan", bucket.getValueInstant("lastScanDate") == null ? "Never" : WHEN.format(bucket.getValueInstant("lastScanDate")),
            "versioning", bucket.getValueString("versioningState") == null ? "Not checked yet" : bucket.getValueString("versioningState"),
            "notes", String.join(", ", notes)));
      }
      return (table(List.of(column("html", "Bucket", "bucket"), column("default", "Role", "role"), column("default", "Connection", "connection"),
            column("default", "Objects", "objects"), column("default", "Size", "size"), column("default", "Last scan", "lastScan"),
            column("default", "Versioning", "versioning"), column("default", "Notes", "notes")), rows,
         "No buckets are configured. Declare them in the qbit config (withBucket) and restart."));
   }



   /*******************************************************************************
    ** 2. Data health: orphaned and missing objects per bucket.
    *******************************************************************************/
   private static TableData health(String prefix) throws QException
   {
      List<QRecord> buckets = query(ObjectStorageTables.BUCKET, new QQueryFilter().withOrderBy(new QFilterOrderBy("alias")));
      List<QRecord> tracked = buckets.stream().filter(b -> Boolean.TRUE.equals(b.getValueBoolean("referenceTracked"))).toList();

      List<Map<String, Object>> rows = new ArrayList<>();
      for(QRecord bucket : tracked)
      {
         boolean scanned      = bucket.getValueInstant("lastReferenceScanDate") != null;
         String  orphanFilter = filterLink(prefix, ObjectStorageTables.OBJECT, "[{\"fieldName\":\"bucketId\",\"operator\":\"EQUALS\",\"values\":[" + bucket.getValueInteger("id") + "]},"
            + "{\"fieldName\":\"referenceCount\",\"operator\":\"EQUALS\",\"values\":[0]}]");
         String  missingFilter = filterLink(prefix, ObjectStorageTables.OBJECT_REFERENCE, "[{\"fieldName\":\"bucketId\",\"operator\":\"EQUALS\",\"values\":[" + bucket.getValueInteger("id") + "]},"
            + "{\"fieldName\":\"missing\",\"operator\":\"EQUALS\",\"values\":[true]}]");
         rows.add(row("bucket", link(prefix, ObjectStorageTables.BUCKET, bucket.getValue("id"), bucket.getValueString("alias")),
            "orphaned", scanned ? anchor(orphanFilter, number(bucket.getValueLong("orphanedCount")) + " objects") + " (" + bytes(bucket.getValueLong("orphanedBytes")) + ")" : "Not scanned yet",
            "missing", scanned ? anchor(missingFilter, number(bucket.getValueLong("missingCount")) + " objects") : "",
            "lastScan", scanned ? WHEN.format(bucket.getValueInstant("lastReferenceScanDate")) : "Never"));
      }
      return (table(List.of(column("html", "Bucket", "bucket"), column("html", "Orphaned", "orphaned"), column("html", "Missing", "missing"),
            column("default", "Last scan", "lastScan")), rows,
         "No bucket tracks references yet, so orphaned and missing objects cannot be counted. Register a reference provider (for example FieldReferenceProvider) and mark the bucket referenceTracked."));
   }



   /*******************************************************************************
    ** 3. Recent changes: the latest 20 operations, linking to the full table.
    *******************************************************************************/
   private static TableData recent(String prefix) throws QException
   {
      List<QRecord> operations = query(ObjectStorageTables.OPERATION, new QQueryFilter().withOrderBy(new QFilterOrderBy("occurredAt", false)).withLimit(20));

      List<Map<String, Object>> rows = new ArrayList<>();
      for(QRecord op : operations)
      {
         rows.add(row("action", link(prefix, ObjectStorageTables.OPERATION, op.getValue("id"), String.valueOf(op.getValueString("action"))),
            "object", op.getValueString("bucketAlias") + "/" + (op.getValueString("objectKey") == null ? "" : op.getValueString("objectKey")),
            "when", op.getValueInstant("occurredAt") == null ? "" : WHEN.format(op.getValueInstant("occurredAt")),
            "actor", op.getValueString("actor") == null ? "" : op.getValueString("actor"),
            "result", op.getValueString("result") + (op.getValueString("errorMessage") == null ? "" : ": " + op.getValueString("errorMessage"))));
      }
      TableData table = table(List.of(column("html", "Action", "action"), column("default", "Object", "object"), column("default", "When", "when"),
            column("default", "Actor", "actor"), column("default", "Result", "result")), rows,
         "No storage writes have been recorded yet. Every write from the app, an action or a scheduled job lands here.");
      return (table.withLinkText("See every operation").withLinkURL(prefix + "/" + ObjectStorageTables.OPERATION));
   }



   /*******************************************************************************
    ** 4. Cache headers: how many indexed objects match the header policy.
    *******************************************************************************/
   private static TableData headers(String prefix) throws QException
   {
      List<QRecord> buckets = query(ObjectStorageTables.BUCKET, new QQueryFilter().withOrderBy(new QFilterOrderBy("alias")));
      List<QRecord> indexed = buckets.stream().filter(b -> Boolean.TRUE.equals(b.getValueBoolean("indexed")) && !"BACKUP".equals(b.getValueString("role"))).toList();

      List<Map<String, Object>> rows = new ArrayList<>();
      for(QRecord bucket : indexed)
      {
         long   total = bucket.getValueLong("objectCount") == null ? 0 : bucket.getValueLong("objectCount");
         long   known = bucket.getValueLong("headersKnownCount") == null ? 0 : bucket.getValueLong("headersKnownCount");
         long   match = bucket.getValueLong("headersMatchingPolicyCount") == null ? 0 : bucket.getValueLong("headersMatchingPolicyCount");
         String coverage;
         if(bucket.getValueInstant("lastScanDate") == null)
         {
            coverage = "Not scanned yet";
         }
         else
         {
            coverage = number(match) + " of " + number(total) + " objects match the header policy; headers known for " + (total == 0 ? 100 : Math.round(known * 100.0 / total)) + "%"
               + (match < total ? ". Run Apply header policy on the objects or the bucket to fix mismatches." : "");
         }
         rows.add(row("bucket", link(prefix, ObjectStorageTables.BUCKET, bucket.getValue("id"), bucket.getValueString("alias")), "coverage", coverage));
      }
      return (table(List.of(column("html", "Bucket", "bucket"), column("default", "Header policy coverage", "coverage")), rows,
         "No indexed bucket, so header coverage cannot be measured. Edge caching lives in the CDN app."));
   }



   /*******************************************************************************
    ** 5. Usage trend: bytes and object count per bucket over 30 days (snapshots).
    *******************************************************************************/
   private static TableData usage(Instant now) throws QException
   {
      List<QRecord> buckets = query(ObjectStorageTables.BUCKET, new QQueryFilter().withOrderBy(new QFilterOrderBy("alias")));
      List<QRecord> usage   = query(ObjectStorageTables.USAGE_DAILY, new QQueryFilter().withCriteria(new QFilterCriteria("snapshotDate", QCriteriaOperator.GREATER_THAN_OR_EQUALS,
         LocalDate.ofInstant(now, ZoneOffset.UTC).minusDays(30))).withOrderBy(new QFilterOrderBy("snapshotDate")));

      Map<Object, List<QRecord>> byBucket = new LinkedHashMap<>();
      for(QRecord row : usage)
      {
         byBucket.computeIfAbsent(row.getValue("bucketId"), k -> new ArrayList<>()).add(row);
      }

      List<Map<String, Object>> rows = new ArrayList<>();
      for(QRecord bucket : buckets)
      {
         List<QRecord> snapshots = byBucket.getOrDefault(bucket.getValue("id"), List.of());
         if(snapshots.isEmpty())
         {
            continue;
         }
         if(snapshots.size() < 2)
         {
            rows.add(row("bucket", bucket.getValueString("alias"), "now", "Collecting since " + snapshots.get(0).getValueString("snapshotDate"), "since", "", "change", ""));
            continue;
         }
         QRecord first = snapshots.get(0);
         QRecord last  = snapshots.get(snapshots.size() - 1);
         long delta = (last.getValueLong("totalBytes") == null ? 0 : last.getValueLong("totalBytes")) - (first.getValueLong("totalBytes") == null ? 0 : first.getValueLong("totalBytes"));
         long objs  = (last.getValueLong("objectCount") == null ? 0 : last.getValueLong("objectCount")) - (first.getValueLong("objectCount") == null ? 0 : first.getValueLong("objectCount"));
         rows.add(row("bucket", bucket.getValueString("alias"),
            "now", number(last.getValueLong("objectCount")) + " objects, " + bytes(last.getValueLong("totalBytes")),
            "since", first.getValueString("snapshotDate") + ": " + number(first.getValueLong("objectCount")) + " objects, " + bytes(first.getValueLong("totalBytes")),
            "change", (objs >= 0 ? "+" : "") + objs + " objects, " + (delta >= 0 ? "+" : "-") + bytes(Math.abs(delta))));
      }
      return (table(List.of(column("default", "Bucket", "bucket"), column("default", "Now", "now"), column("default", "Since", "since"), column("default", "Change", "change")), rows,
         "No usage snapshots yet. The nightly snapshot records bucket size and object count from the index; a trend appears after two days."));
   }



   /*******************************************************************************
    ** 6. Connections: last test and result, with a nudge when never tested or old.
    *******************************************************************************/
   private static TableData connections(String prefix, Instant now) throws QException
   {
      List<QRecord> connections = query(ObjectStorageTables.CONNECTION, new QQueryFilter().withOrderBy(new QFilterOrderBy("name")));

      List<Map<String, Object>> rows = new ArrayList<>();
      for(QRecord c : connections)
      {
         Instant tested = c.getValueInstant("lastTestedAt");
         String  nudge  = tested == null ? "Never tested: run Test connection on the record."
            : ChronoUnit.DAYS.between(tested, now) > 30 ? "Last tested more than 30 days ago." : "";
         if(c.getValueString("presignWarning") != null)
         {
            nudge = (nudge.isEmpty() ? "" : nudge + " ") + c.getValueString("presignWarning");
         }
         rows.add(row("connection", link(prefix, ObjectStorageTables.CONNECTION, c.getValue("id"), c.getValueString("name")),
            "type", c.getValueString("providerType") == null ? "" : c.getValueString("providerType"),
            "lastTest", tested == null ? "Never" : WHEN.format(tested),
            "result", c.getValueString("lastTestStatus") == null ? "" : c.getValueString("lastTestStatus"),
            "note", nudge));
      }
      return (table(List.of(column("html", "Connection", "connection"), column("default", "Type", "type"), column("default", "Last test", "lastTest"),
            column("default", "Result", "result"), column("default", "Note", "note")), rows,
         "No connections are configured."));
   }



   /*******************************************************************************
    ** A link to a record.
    *******************************************************************************/
   private static String link(String prefix, String table, Object id, String text)
   {
      return (anchor(prefix + "/" + table + "/" + id, text));
   }



   /*******************************************************************************
    ** A visibly styled link that inherits the theme text color, so it reads in
    ** both light and dark.
    *******************************************************************************/
   static String anchor(String href, String text)
   {
      return ("<a href=\"" + esc(href) + "\" style=\"" + LINK + "\">" + esc(text) + "</a>");
   }



   /*******************************************************************************
    ** A link to a table filtered by criteria JSON.
    *******************************************************************************/
   private static String filterLink(String prefix, String table, String criteriaJson)
   {
      String filter = "{\"criteria\":" + criteriaJson + ",\"booleanOperator\":\"AND\"}";
      return (prefix + "/" + table + "?filter=" + URLEncoder.encode(filter, StandardCharsets.UTF_8));
   }



   /*******************************************************************************
    ** A count with thousands separators.
    *******************************************************************************/
   private static String number(Long value)
   {
      return (value == null ? "0" : String.format("%,d", value));
   }



   /*******************************************************************************
    ** Bytes as KB/MB/GB.
    *******************************************************************************/
   static String bytes(Long value)
   {
      if(value == null)
      {
         return ("0 B");
      }
      String[]   units = { "B", "KB", "MB", "GB", "TB" };
      BigDecimal v     = new BigDecimal(value);
      int        unit  = 0;
      while(v.compareTo(BigDecimal.valueOf(1024)) >= 0 && unit < units.length - 1)
      {
         v = v.divide(BigDecimal.valueOf(1024), 4, java.math.RoundingMode.HALF_UP);
         unit++;
      }
      return (unit == 0 ? value + " B" : v.setScale(1, java.math.RoundingMode.HALF_UP) + " " + units[unit]);
   }



   /*******************************************************************************
    ** HTML-escape.
    *******************************************************************************/
   private static String esc(String s)
   {
      return (s == null ? "" : ValueUtils.getValueAsString(s).replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;"));
   }
}
