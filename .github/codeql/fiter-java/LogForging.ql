/**
 * @name Untrusted data written to a log without neutralisation (CWE-117)
 * @description Approximates Veracode's CWE-117 check, calibrated on its 16 Dec 2026 report: request input, database values, framework-supplied
 *              arguments (including exceptions) and values derived from them reach a logger call
 *              without passing a recognised cleanser.
 * @kind path-problem
 * @problem.severity warning
 * @id fiter/java/log-forging
 * @tags security
 *       external/cwe/cwe-117
 */

import java
import semmle.code.java.dataflow.TaintTracking
import semmle.code.java.dataflow.FlowSources
import semmle.code.java.security.LogInjection

class JsonCommandType extends RefType {
  JsonCommandType() { this.hasQualifiedName("org.apache.fineract.infrastructure.core.api", "JsonCommand") }
}

/** A Spring Data repository type. */
class SpringDataRepository extends RefType {
  SpringDataRepository() {
    this.getAnAncestor().getSourceDeclaration().hasQualifiedName("org.springframework.data.repository", "Repository")
  }
}

/** A call whose result comes from the database. */
class DatabaseRead extends MethodCall {
  DatabaseRead() {
    exists(RefType t | t = this.getMethod().getDeclaringType().getSourceDeclaration() |
      t instanceof SpringDataRepository
      or
      t.getAnAncestor().hasQualifiedName("org.springframework.jdbc.core", ["JdbcOperations", "JdbcTemplate"]) and
      this.getMethod().getName().matches("query%")
      or
      t.getAnAncestor().hasQualifiedName("org.springframework.jdbc.core.namedparam", ["NamedParameterJdbcOperations", "NamedParameterJdbcTemplate"]) and
      this.getMethod().getName().matches("query%")
      or
      t.getAnAncestor().hasQualifiedName("java.sql", "ResultSet") and this.getMethod().getName().matches("get%")
      or
      t.getAnAncestor().hasQualifiedName("org.springframework.jdbc.support.rowset", "SqlRowSet") and
      this.getMethod().getName().matches("get%")
      or
      t.getAnAncestor().hasQualifiedName(["jakarta.persistence", "javax.persistence"], ["EntityManager", "Query", "TypedQuery"]) and
      this.getMethod().getName().regexpMatch("find|getResultList|getSingleResult|getResultStream|getReference")
    ) and
    not this.getType() instanceof VoidType
  }
}

/** Parameters of public methods that no code in the repository calls: framework or HTTP entry points. */
predicate entryPointParameter(Parameter p) {
  exists(Method m |
    p = m.getAParameter() and
    m.fromSource() and
    m.isPublic() and
    not m.getDeclaringType() instanceof Interface and
    not exists(m.getAReference()) and
    not exists(Method sup | m.overridesOrInstantiates(sup) and sup.fromSource() and exists(sup.getAReference())) and
    not exists(Method sub | sub.overridesOrInstantiates(m) and exists(sub.getAReference()))
  )
}

/** A logger call: SLF4J, java.util.logging, Log4j or commons-logging. */
class LoggerCall extends MethodCall {
  LoggerCall() {
    this.getMethod().getDeclaringType().getAnAncestor().hasQualifiedName(["org.slf4j", "org.apache.commons.logging"], ["Logger", "Log"]) and
    this.getMethod().getName() = ["trace", "debug", "info", "warn", "error", "fatal"]
    or
    this.getMethod().getDeclaringType().getAnAncestor().hasQualifiedName(["org.apache.logging.log4j", "org.apache.log4j"], ["Logger", "Category"]) and
    this.getMethod().getName() = ["trace", "debug", "info", "warn", "error", "fatal", "log"]
    or
    this.getMethod().getDeclaringType().getAnAncestor().hasQualifiedName("java.util.logging", "Logger") and
    this.getMethod().getName() = ["severe", "warning", "info", "config", "fine", "finer", "finest", "log", "logp"]
  }
}

/** A call to a cleanser Veracode recognises, or to the project's escaping helpers. */
predicate cleanser(MethodCall mc) {
  // only escapers that neutralise line breaks
  mc.getMethod().getDeclaringType().hasQualifiedName(["org.apache.commons.text", "org.apache.commons.lang3", "org.apache.commons.lang"], "StringEscapeUtils") and
  mc.getMethod().getName() = ["escapeJava", "escapeJson", "escapeEcmaScript"]
  or
  mc.getMethod().getDeclaringType().hasQualifiedName("org.apache.fineract.infrastructure.security.utils", "LogParameterEscapeUtil") and
  mc.getMethod().getName() = ["escapeLogParameter", "escapeLogMDCParameter"]
  or
  mc.getMethod().getDeclaringType().hasQualifiedName("org.apache.fineract.infrastructure.core.logging", "EscapedException") and
  mc.getMethod().getName() = "of"
}

module Cwe117Config implements DataFlow::ConfigSig {
  predicate isSource(DataFlow::Node src) {
    src instanceof RemoteFlowSource
    or
    exists(MethodCall mc |
      mc.getMethod().getDeclaringType() instanceof JsonCommandType and
      not mc.getType() instanceof VoidType and
      src.asExpr() = mc
    )
    or
    exists(Parameter p | p.getType() instanceof JsonCommandType and src.asParameter() = p)
    or
    src.asExpr() instanceof DatabaseRead
    or
    entryPointParameter(src.asParameter())
  }

  predicate isSink(DataFlow::Node sink) {
    (
      exists(LoggerCall lc | sink.asExpr() = lc.getAnArgument())
      or
      sink instanceof LogInjectionSink
    ) and
    // a constant format string is not untrusted
    not sink.asExpr() instanceof CompileTimeConstantExpr and
    // markers are not printed as text
    not sink.asExpr().getType().(RefType).getAnAncestor().hasQualifiedName("org.slf4j", "Marker") and
    // SafeLogger passes its callers' format string through; callers pass constants (Veracode did not
    // flag the uncalled format overloads on the scanned commit)
    not exists(Parameter p |
      p.getCallable().getDeclaringType().hasQualifiedName("org.apache.fineract.infrastructure.core.logging", "SafeLogger") and
      p.getName() = "format" and
      sink.asExpr() = p.getAnAccess()
    )
  }

  predicate isBarrier(DataFlow::Node n) {
    n instanceof LogInjectionSanitizer
    or
    exists(MethodCall mc | cleanser(mc) and n.asExpr() = mc)
  }

  predicate isAdditionalFlowStep(DataFlow::Node n1, DataFlow::Node n2) {
    // repository / JDBC reads: argument -> result
    exists(DatabaseRead r | n1.asExpr() = r.getAnArgument() and n2.asExpr() = r)
    or
    // getters and conversions on a tainted object (entities, DTOs, exceptions, records)
    exists(MethodCall mc |
      not cleanser(mc) and
      mc.getMethod().getName().regexpMatch("(get|is|to|name|value|find|retrieve).*") and
      not mc.getType() instanceof VoidType and
      n1.asExpr() = mc.getQualifier() and
      n2.asExpr() = mc
    )
    or
    // collections, streams and Optionals
    exists(MethodCall mc |
      mc.getMethod().getDeclaringType().getPackage().getName() = ["java.util", "java.util.stream"] and
      n1.asExpr() = mc.getQualifier() and
      n2.asExpr() = mc
    )
    or
    // variables captured by lambdas and anonymous classes
    exists(LocalScopeVariable v, VarAccess outer, VarAccess inner |
      outer = v.getAnAccess() and
      inner = v.getAnAccess() and
      outer.getEnclosingCallable() = v.getCallable() and
      inner.getEnclosingCallable() != v.getCallable() and
      n1.asExpr() = outer and
      n2.asExpr() = inner
    )
    or
    exists(EnhancedForStmt f | n1.asExpr() = f.getExpr() and n2.asExpr() = f.getVariable())
  }
}

module Cwe117Flow = TaintTracking::Global<Cwe117Config>;

import Cwe117Flow::PathGraph

from Cwe117Flow::PathNode source, Cwe117Flow::PathNode sink, MethodCall call
where
  Cwe117Flow::flowPath(source, sink) and
  sink.getNode().asExpr() = call.getAnArgument()
select call, source, sink, "Untrusted value reaches a log call ($@).", source.getNode(), "source"
