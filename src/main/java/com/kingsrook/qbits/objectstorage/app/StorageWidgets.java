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


import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import com.kingsrook.qbits.objectstorage.ObjectStorageQBitConfig;
import com.kingsrook.qbits.objectstorage.internal.ConfigSync;
import com.kingsrook.qbits.objectstorage.internal.ObjectStorageRuntime;
import com.kingsrook.qbits.objectstorage.model.ObjectStorageTables;
import com.kingsrook.qqq.backend.core.actions.dashboard.widgets.AbstractWidgetRenderer;
import com.kingsrook.qqq.backend.core.exceptions.QException;
import com.kingsrook.qqq.backend.core.model.actions.widgets.RenderWidgetInput;
import com.kingsrook.qqq.backend.core.model.actions.widgets.RenderWidgetOutput;
import com.kingsrook.qqq.backend.core.model.dashboard.widgets.WidgetType;
import com.kingsrook.qqq.backend.core.model.metadata.code.QCodeReference;
import com.kingsrook.qqq.backend.core.model.metadata.dashboard.QWidgetMetaData;
import com.kingsrook.qqq.backend.core.model.metadata.layout.QAppMetaData;
import com.kingsrook.qqq.backend.core.model.metadata.layout.QAppSection;
import com.kingsrook.qqq.backend.core.model.metadata.layout.QIcon;
import com.kingsrook.qqq.backend.core.model.metadata.tables.QTableMetaData;


/*******************************************************************************
 ** The Admin -> Storage app: home widgets (typed tables, the single owner of
 ** storage data) and the nav of the main tables: Buckets, Objects and
 ** Connections; Operations under Activity; the two rule tables under Settings.
 ** Sub-tables (capabilities, folders, versions, references, usage) appear as
 ** relations and child lists on their parents, not in the nav. Processes are
 ** never added to the nav.
 *******************************************************************************/
public final class StorageWidgets
{
   public static final String SETUP_WIDGET       = "objectStorageSetup";
   public static final String BUCKETS_WIDGET     = "objectStorageBuckets";
   public static final String HEALTH_WIDGET      = "objectStorageHealth";
   public static final String RECENT_WIDGET      = "objectStorageRecent";
   public static final String HEADERS_WIDGET     = "objectStorageHeaders";
   public static final String USAGE_WIDGET       = "objectStorageUsage";
   public static final String CONNECTIONS_WIDGET = "objectStorageConnections";

   /** The home's widgets, in order. */
   public static final List<String> HOME_WIDGETS = List.of(SETUP_WIDGET, BUCKETS_WIDGET, HEALTH_WIDGET, RECENT_WIDGET, HEADERS_WIDGET, USAGE_WIDGET,
      CONNECTIONS_WIDGET);



   /*******************************************************************************
    ** Utility class.
    *******************************************************************************/
   private StorageWidgets()
   {
   }



   /*******************************************************************************
    ** The widgets.
    *******************************************************************************/
   public static List<QWidgetMetaData> widgets()
   {
      List<QWidgetMetaData> widgets = new ArrayList<>();
      widgets.add(homeWidget(SETUP_WIDGET, "Setup", 12));
      widgets.add(homeWidget(BUCKETS_WIDGET, "Buckets", 12));
      widgets.add(homeWidget(HEALTH_WIDGET, "Data health", 6));
      widgets.add(homeWidget(RECENT_WIDGET, "Recent changes", 6));
      widgets.add(homeWidget(HEADERS_WIDGET, "Cache headers", 6));
      widgets.add(homeWidget(USAGE_WIDGET, "Usage trend", 6));
      widgets.add(homeWidget(CONNECTIONS_WIDGET, "Connections", 12));
      return (widgets);
   }



   /*******************************************************************************
    ** One typed table widget of the home.
    *******************************************************************************/
   private static QWidgetMetaData homeWidget(String name, String label, int gridColumns)
   {
      return (new QWidgetMetaData().withName(name).withLabel(label).withType(WidgetType.TABLE.getType())
         .withCodeReference(new QCodeReference(HomeRenderer.class)).withGridColumns(gridColumns).withIsCard(true)
         .withPermissionRules(ObjectStorageTables.permissionRules()));
   }



   /*******************************************************************************
    ** The app. Nav entries are the home and the main tables.
    *******************************************************************************/
   public static QAppMetaData app(ObjectStorageQBitConfig config, List<QTableMetaData> tables)
   {
      QAppMetaData app = new QAppMetaData()
         .withName(config.getAppName())
         .withLabel(config.getAppLabel())
         .withIcon(new QIcon("inventory_2"))
         .withPermissionRules(ObjectStorageTables.permissionRules())
         .withWidgets(HOME_WIDGETS)
         .withSection(new QAppSection().withName("storage").withLabel("Storage").withIcon(new QIcon("inventory_2"))
            .withTables(List.of(ObjectStorageTables.BUCKET, ObjectStorageTables.OBJECT, ObjectStorageTables.CONNECTION)))
         .withSection(new QAppSection().withName("activity").withLabel("Activity").withIcon(new QIcon("history"))
            .withTables(List.of(ObjectStorageTables.OPERATION)))
         .withSection(new QAppSection().withName("settings").withLabel("Settings").withIcon(new QIcon("tune"))
            .withTables(List.of(ObjectStorageTables.HEADER_RULE, ObjectStorageTables.PROTECTION_RULE)));
      for(String navTable : ObjectStorageTables.NAV_TABLES)
      {
         for(QTableMetaData table : tables)
         {
            if(table.getName().equals(navTable))
            {
               app.withChild(table);
            }
         }
      }
      return (app);
   }



   /*******************************************************************************
    ** The prefix of table and record links: /app, so a link is /app/<tableName>
    ** (the frontend serves every table, in any app, at that one flat route).
    *******************************************************************************/
   public static String tablePathPrefix()
   {
      return (ObjectStorageRuntime.isInstalled() ? ObjectStorageRuntime.getConfig().getTablePathPrefix() : "/app");
   }



   /*******************************************************************************
    ** Storage home renderer: one typed table per home widget, chosen by the
    ** widget's name.
    *******************************************************************************/
   public static class HomeRenderer extends AbstractWidgetRenderer
   {
      /*******************************************************************************
       ** Render.
       *******************************************************************************/
      @Override
      public RenderWidgetOutput render(RenderWidgetInput input) throws QException
      {
         ConfigSync.ensureSynced();
         return (new RenderWidgetOutput(StorageHome.render(input.getWidgetMetaData().getName(), tablePathPrefix(), Instant.now())));
      }
   }
}
