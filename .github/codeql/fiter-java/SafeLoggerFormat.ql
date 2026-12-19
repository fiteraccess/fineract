/**
 * @name SafeLogger format string is not a constant
 * @description SafeLogger escapes every argument but passes the format string through unchanged, on the
 *              assumption that it is a constant written at the call site. A format built from data could
 *              still forge log lines (CWE-117). Put the data in an argument instead.
 * @kind problem
 * @problem.severity warning
 * @id fiter/java/safelogger-non-constant-format
 * @tags security
 *       external/cwe/cwe-117
 */

import java

from MethodCall call, Parameter format, int i
where
  call.getMethod().getDeclaringType().hasQualifiedName("org.apache.fineract.infrastructure.core.logging", "SafeLogger") and
  format = call.getMethod().getParameter(i) and
  format.getName() = "format" and
  not call.getArgument(i) instanceof CompileTimeConstantExpr
select call.getArgument(i), "SafeLogger format string is not a constant: pass the data as an argument."
