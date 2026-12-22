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

package com.kingsrook.qbits.objectstorage.processes;


import java.io.Serializable;
import java.util.List;
import java.util.Map;
import com.kingsrook.qbits.objectstorage.testsupport.ProcessRunner;


/*******************************************************************************
 ** Runs an action the way the UI does after the input form: the form's values
 ** are process values, then Review, then Result.
 *******************************************************************************/
final class ProcessRunnerWithInputs
{
   /*******************************************************************************
    ** Utility class.
    *******************************************************************************/
   private ProcessRunnerWithInputs()
   {
   }



   /*******************************************************************************
    ** Review and Result with input values.
    *******************************************************************************/
   static ProcessRunner.Run run(String process, String recordIds, Map<String, Serializable> inputs) throws Exception
   {
      return (ProcessRunner.run(process, recordIds, inputs));
   }



   /*******************************************************************************
    ** Review only, with input values.
    *******************************************************************************/
   static List<String> review(String process, String recordIds, Map<String, Serializable> inputs) throws Exception
   {
      return (ProcessRunner.review(process, recordIds, inputs));
   }
}
