====================
Annotation reference
====================

.. contents:: Table of contents
   :local:

This page is the complete reference for the M&C annotation API. For discussion and examples, see
:doc:`../development-app/monitor-and-control`.

The annotations live in ``esa.mo.nmf.annotations``.

``@Parameter``
--------------

Applied to a field. Registers the field as an MC Parameter.

.. list-table::
   :header-rows: 1
   :widths: 28 12 60

   * - Attribute
     - Default
     - Description
   * - ``name``
     - ``""``
     - Parameter name. Defaults to the field name.
   * - ``description``
     - ``""``
     - Description shown to consumers.
   * - ``malType``
     - ``""``
     - MAL type. Auto-detected for ``Attribute`` subtypes and built-in Java types.
   * - ``rawUnit``
     - ``""``
     - Unit string (e.g. ``"degC"``).
   * - ``reportingEnabled``
     - ``true``
     - Whether report generation is enabled at startup.
   * - ``reportIntervalSeconds``
     - ``0``
     - Periodic generation interval; ``0`` disables periodic generation.
   * - ``validityExpressionFieldName``
     - ``""``
     - Name of a field holding a ``ParameterExpression`` for validity.
   * - ``readOnly``
     - ``false``
     - Reject writes if true. Always true for ``final`` fields.
   * - ``restored``
     - ``true``
     - Restore the last-known value on startup.
   * - ``onGetFunction``
     - ``""``
     - Name of a public, no-argument method called before each read.
   * - ``aggregations``
     - ``{}``
     - Names of aggregations this parameter belongs to.

``@Action``
-----------

Applied to a method. Registers the method as an MC Action.

.. list-table::
   :header-rows: 1
   :widths: 18 12 70

   * - Attribute
     - Default
     - Description
   * - ``name``
     - ``""``
     - Action name. Defaults to the method name.
   * - ``description``
     - ``""``
     - Description shown to consumers.
   * - ``stepCount``
     - ``0``
     - Number of progress stages reported; ``0`` for single-shot.

The annotated method must have this signature:

.. code-block:: java

   public void <name>(
       Long actionInstanceObjId,
       MALInteraction interaction,
       <optional @ActionParameter arguments>) throws ExecutionFailedException;

The method returns nothing on success. Throw ``ExecutionFailedException`` with a descriptive message to
signal a failure — the message is captured in the ``monitorExecution`` update and the archived
``ExecutionStatus``.

``@ActionParameter``
--------------------

Applied to each non-required parameter of an ``@Action`` method.

.. list-table::
   :header-rows: 1
   :widths: 35 15 50

   * - Attribute
     - Default
     - Description
   * - ``name`` *(required)*
     - —
     - Parameter display name.
   * - ``description``
     - ``""``
     - Description shown to consumers.
   * - ``rawType``
     - ``AttributeType.STRING_VALUE``
     - Raw MAL attribute type ordinal.
   * - ``rawUnit``
     - ``""``
     - Unit of the raw value.

``@Aggregation``
----------------

Applied to the adapter class. Declares an aggregation that the ``@Parameter`` fields of the class join through their
``aggregations`` attribute. It can be repeated, once per aggregation.

.. list-table::
   :header-rows: 1
   :widths: 30 25 45

   * - Attribute
     - Default
     - Description
   * - ``id`` *(required)*
     - —
     - Aggregation name.
   * - ``description``
     - ``""``
     - Description shown to consumers.
   * - ``category``
     - ``AggregationCategory.GENERAL_VALUE``
     - Category of the aggregation.
   * - ``reportInterval``
     - ``0``
     - Periodic report interval, in seconds.
   * - ``sendUnchanged``
     - ``false``
     - Whether unchanged values are also sent.
   * - ``sampleInterval``
     - ``0``
     - Interval between samples of the parameters, in seconds.
   * - ``reportingEnabled``
     - ``false``
     - Whether report generation is enabled at startup.
   * - ``filterEnabled``
     - ``false``
     - Whether the filter is enabled.
   * - ``filterTimeout``
     - ``0``
     - Timeout of the filter.
   * - ``thresholdFilterFieldName``
     - ``""``
     - Name of a field holding the threshold filter.
