=====================================
Adding Monitor & Control capabilities
=====================================

.. contents:: Table of contents
   :local:

Monitor & Control (M&C) integration is the mechanism by which an app exposes its state and behaviour:
telemetry parameters that ground operators can read and subscribe to, actions they can invoke, alerts the app
can raise, and aggregations that group related parameters.

The NMF provides two equivalent APIs for M&C integration. Pick the one that matches your style:

- `Listener-interface API`_ — extend ``SimpleMonitorAndControlAdapter`` and override explicit methods for each
  operation. No reflection at runtime; all dispatch is explicit. Closer to the underlying MO service
  interface.
- `Annotation API`_ — extend ``MonitorAndControlNMFAdapter`` and annotate fields and methods with
  ``@Parameter``, ``@Action``, and ``@ActionParameter``. More compact for apps with many parameters and
  actions; relies on reflection at registration time to discover annotated members.

Both APIs ultimately register the same definitions in the app's own M&C services, and the resulting
app is indistinguishable from the consumer side. The :doc:`worked-example` page implements the same app twice
— once with each API — so you can compare them side by side.

The MC services
---------------

The MC service category provides four services. An app's adapter exposes whichever of these are relevant to
its behaviour:

- **Parameter** — read, set, and subscribe to telemetry values.
- **Action** — invoke commands, optionally with multi-stage progress reporting.
- **Aggregation** — group parameters into reports published as a unit.
- **Alert** — publish operational alerts.

See :doc:`../concepts/mo-architecture` for where the MC services sit in the broader CCSDS MO stack.

Listener-interface API
----------------------

The listener-interface API exposes parameters and actions through explicit method calls on the
``SimpleMonitorAndControlAdapter`` superclass. No reflection is involved at runtime.

Adapter skeleton
^^^^^^^^^^^^^^^^

.. code-block:: java

   import esa.mo.nmf.MCRegistration;
   import esa.mo.nmf.MCRegistration.RegistrationMode;
   import esa.mo.nmf.SimpleMonitorAndControlAdapter;
   import org.ccsds.moims.mo.mal.structures.*;
   import org.ccsds.moims.mo.mc.structures.*;

   public class MyAppAdapter extends SimpleMonitorAndControlAdapter {

       @Override
       public void initialRegistrations(MCRegistration r) {
           r.setMode(RegistrationMode.DONT_UPDATE_IF_EXISTS);
           // register parameters
           // register actions
       }

       @Override
       public Serializable onGetValueSimple(String name) { ... }

       @Override
       public boolean onSetValueSimple(String name, Serializable value) { ... }

       @Override
       public boolean actionArrivedSimple(String name, Serializable[] values, Long id) { ... }
   }

Registering parameters
^^^^^^^^^^^^^^^^^^^^^^

Parameters are registered during ``initialRegistrations`` by building a ``ParameterDefinitionList`` and
passing it to ``r.registerParameters(defs)``:

.. code-block:: java

   ParameterDefinitionList defs = new ParameterDefinitionList();
   defs.add(new ParameterDefinition(
           new Identifier("temperatureC"),
           "Sensor temperature in degrees Celsius",
           AttributeType.FLOAT,
           "degC",
           false,                  // reportingEnabled
           new Duration(3),        // reportInterval
           null,                   // validityExpression
           false                   // readOnly
   ));
   r.registerParameters(defs);

A parameter is identified by its name (the ``Identifier``); the same name is used when handling reads and
writes.

Reading parameter values
~~~~~~~~~~~~~~~~~~~~~~~~

When a consumer queries a parameter, the framework calls ``onGetValueSimple(String name)``. The adapter
returns the current value:

.. code-block:: java

   private float temperatureC = 0.0f;

   @Override
   public Serializable onGetValueSimple(String name) {
       switch (name) {
           case "temperatureC": return temperatureC;
           default: return null;
       }
   }

Writing parameter values
~~~~~~~~~~~~~~~~~~~~~~~~

When a consumer writes a parameter, ``onSetValueSimple(String name, Serializable value)`` is called. Return
``true`` to confirm the assignment, ``false`` to reject it.
A rejected value is neither stored nor published, and the consumer gets an Invalid Argument error:

.. code-block:: java

   @Override
   public boolean onSetValueSimple(String name, Serializable value) {
       if ("temperatureC".equals(name)) {
           temperatureC = ((Number) value).floatValue();
           return true;
       }
       return false;
   }

Registering actions
^^^^^^^^^^^^^^^^^^^

Actions are registered similarly:

.. code-block:: java

   ActionDefinitionList actions = new ActionDefinitionList();
   ArgumentDefinitionList args = new ArgumentDefinitionList();
   args.add(new ArgumentDefinition(new Identifier("setpoint"), null, AttributeType.DOUBLE, "-"));
   actions.add(new ActionDefinition(
           new Identifier("reset"),
           "Reset the sensor",
           new UShort(0),          // progressStepCount (0 = single-shot)
           args
   ));
   r.registerActions(actions);

Handling action invocations
~~~~~~~~~~~~~~~~~~~~~~~~~~~

When a consumer invokes an action, ``actionArrivedSimple(String name, Serializable[] values, Long
executionId)`` is called. Return ``true`` on success, ``false`` on failure.
Each entry of ``values`` is an ``AttributeValue``, which holds the argument as a MAL attribute:

.. code-block:: java

   @Override
   public boolean actionArrivedSimple(String name, Serializable[] values, Long executionId) {
       if ("reset".equals(name)) {
           Attribute argument = ((AttributeValue) values[0]).getValue();
           double setpoint = (Double) Attribute.attribute2JavaType(argument);
           if (setpoint < 0) {
               return false;
           }
           applyReset(setpoint);
           return true;
       }
       return false;
   }

``actionArrivedSimple`` cannot throw a checked exception, so a failure has only a generic message.
To report a descriptive one, override ``actionArrived`` instead, which may throw an ``ExecutionFailedException``.

When an ``ExecutionFailedException`` is thrown (from either API), its message is automatically captured in
the ``comment`` field of the ``monitorExecution`` update sent to the ground and in the
``ExecutionStatus`` record stored in the archive for historical tracking.

Multi-stage actions
~~~~~~~~~~~~~~~~~~~

For actions that take more than a moment, declare a non-zero step count when registering, then report progress
from the action handler:

.. code-block:: java

   connector.reportExecutionProgress(true, 0, currentStage, totalStages, executionId);

The Action service of the App publishes each progress update through its ``monitorExecution`` operation, and
stores it in the COM Archive as an ExecutionStatus object.

Reference example
^^^^^^^^^^^^^^^^^

The ``sdk/examples-apps/hello-world-simple`` example uses this API end to end and is a good starting point
for adaptation.

Annotation API
--------------

The annotation API exposes parameters and actions by annotating fields and methods on a subclass of
``MonitorAndControlNMFAdapter``. At registration time, the framework uses reflection to discover annotated
members and registers the corresponding definitions in the app's own M&C services.

The annotation classes live in ``esa.mo.nmf.annotations``:

- ``@Parameter`` — declares a parameter from a field.
- ``@Action`` — declares an action from a method.
- ``@ActionParameter`` — declares an argument of an action.
- ``@Aggregation`` — declares a parameter aggregation, on the adapter class.

Adapter skeleton
^^^^^^^^^^^^^^^^

.. code-block:: java

   import esa.mo.nmf.MonitorAndControlNMFAdapter;
   import esa.mo.nmf.annotations.Action;
   import esa.mo.nmf.annotations.ActionParameter;
   import esa.mo.nmf.annotations.Parameter;
   import org.ccsds.moims.mo.mal.provider.MALInteraction;
   import org.ccsds.moims.mo.mc.ExecutionFailedException;

   public class MyAppAdapter extends MonitorAndControlNMFAdapter {
       // fields with @Parameter
       // methods with @Action
   }

``@Parameter``
^^^^^^^^^^^^^^

Apply ``@Parameter`` to a field whose value is the parameter's value. The annotation accepts:

- ``name`` — the parameter name. Defaults to the field name when empty.
- ``description`` — text shown to the consumer.
- ``rawUnit`` — unit string (e.g. ``"degC"``, ``"rad/s"``).
- ``reportingEnabled`` — whether automatic report generation is on at startup.
- ``reportIntervalSeconds`` — interval for periodic reporting; ``0`` disables periodic generation.
- ``readOnly`` — rejects writes if ``true``. Always ``true`` for ``final`` fields.
- ``onGetFunction`` — name of a no-argument method called immediately before the value is read, used to
  refresh the field. The method must be ``public``.

Example:

.. code-block:: java

   @Parameter(description = "Sensor temperature",
              rawUnit = "degC",
              reportIntervalSeconds = 3,
              onGetFunction = "refreshTemperature")
   private float temperatureC = 0.0f;

   public void refreshTemperature() {
       temperatureC = sensor.readCelsius();
   }

Writes are dispatched automatically to the annotated field unless ``onSetValue`` is overridden in the adapter.

``@Action``
^^^^^^^^^^^

Apply ``@Action`` to a method. The annotation accepts:

- ``name`` — the action name. Defaults to the method name when empty.
- ``description`` — text shown to the consumer.
- ``stepCount`` — number of progress stages reported by the action. ``0`` for single-shot actions.

The method signature must be:

.. code-block:: java

   public void <name>(
       Long actionInstanceObjId,
       MALInteraction interaction,
       <optional @ActionParameter arguments>) throws ExecutionFailedException;

The method returns nothing on success. To signal a failure, throw an ``ExecutionFailedException`` with a
descriptive message. The message is automatically captured in the ``comment`` field of both the
``monitorExecution`` update sent to the ground and the ``ExecutionStatus`` record stored in the archive.

``@ActionParameter``
~~~~~~~~~~~~~~~~~~~~

Each argument after the two required ones must be annotated with ``@ActionParameter``:

- ``name`` (required) — the parameter's display name.
- ``description`` — text shown to the consumer.
- ``rawType`` — MAL attribute type ordinal (defaults to ``AttributeType.STRING_VALUE``).
- ``rawUnit`` — unit of the raw value.

Example:

.. code-block:: java

   @Action(description = "Reset the sensor", stepCount = 0)
   public void reset(
           Long actionInstanceObjId,
           MALInteraction interaction,
           @ActionParameter(name = "setpoint") Double setpoint)
               throws ExecutionFailedException {
       if (setpoint < 0) {
           throw new ExecutionFailedException("Setpoint must be non-negative");
       }
       applyReset(setpoint);
   }

Multi-stage actions
~~~~~~~~~~~~~~~~~~~

For an action with non-zero ``stepCount``, call ``connector.reportExecutionProgress(...)`` after each
stage; see the `Listener-interface API`_ section above for the signature.

Caveats
^^^^^^^

- **Reflection at registration.** The framework scans the adapter class at registration time. Field and method
  names referenced in ``onGetFunction``, ``validityExpressionFieldName``, and similar attributes are
  resolved by name and not checked at compile time; mistyped names surface only at runtime.
- **No method-level call paths.** All dispatch goes through the annotated members, so static analysis tools
  that look for unused methods may flag annotated handlers as unused.
- **Equivalent to the listener API.** The set of MO objects ultimately registered is the same. Choose the API
  that matches your style and the project's coding conventions.

Reference example
^^^^^^^^^^^^^^^^^

The ``sdk/examples-apps/all-mc-services`` and ``sdk/examples-apps/camera-acquisitor-system`` examples use
this API end to end.

Archiving parameter and aggregation values
------------------------------------------

By default, the Parameter service stores every value it publishes in the COM Archive,
so that the ground can retrieve the history later.
This covers the periodic reports of a definition and the values that the app pushes with ``pushParameterValue(name, value)``.
The Aggregation service does the same for the aggregation values it publishes.

The ``esa.nmf.parameters.storeInArchive`` system property turns this off.
Set it in the app's ``provider.properties``:

.. code-block:: properties

   esa.nmf.parameters.storeInArchive=false

The values are then still published to subscribers but no longer archived.
The default is ``true``.
Despite its name, the property applies to both parameter and aggregation values.

Two exceptions apply:

- ``pushParameterValue(name, value, storeIt)`` ignores the property and archives the value only when ``storeIt`` is ``true``.
- A value pushed for a definition whose reporting is disabled is neither published nor archived.
