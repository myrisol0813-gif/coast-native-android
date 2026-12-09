import pathlib, re, sys, xml.etree.ElementTree as ET
raw=pathlib.Path(sys.argv[1]).read_text(errors="replace")
# Print precise source/line, task, and a fixed error classification.
# Never expose raw dependency URLs, environment, settings or private data.
classes={
  "dependency_resolution":r"Could not (?:resolve|download|find) ",
  "daemon_disappeared":r"Gradle build daemon disappeared",
  "compiler":r"(?:Compilation error|Kotlin compilation|^e: )",
  "java_heap":r"(?:OutOfMemoryError|Java heap space)",
  "disk":r"No space left on device",
  "network_timeout":r"(?:ConnectTimeoutException|SocketTimeoutException|Read timed out)",
  "toolchain":r"(?:No matching toolchains|SDK location not found|NDK.*not found)",
  "task_execution":r"Execution failed for task",
  "unit_test_failure":r"There were failing tests"
}
found=[key for key,pattern in classes.items() if re.search(pattern,raw,re.M)]
print("GRADLE_FAILURE_CLASS",",".join(found) or "unclassified")
# Print only the JUnit method signature, not arbitrary test output.
import subprocess
for p in pathlib.Path("app/build").rglob("LocalRestJournalTest.class"):
    sig=subprocess.run(["javap",str(p)],capture_output=True,text=True).stdout
    for line in sig.splitlines():
        if "largeJournalZipGroupRestoresWholeAndRejectsMissingShard(" in line: print("JVM_TEST_SIGNATURE",line.strip())
# Only emit Maven coordinates and numeric HTTP status, never repository
# URLs, credentials, query strings, raw Gradle logs or environment.
coords=set(re.findall(r"Could not (?:resolve|find) ([A-Za-z0-9_.-]+:[A-Za-z0-9_.-]+:[A-Za-z0-9_.+-]+)",raw))
for coordinate in sorted(coords)[:40]: print("DEPENDENCY_COORDINATE",coordinate)
for status in sorted(set(re.findall(r"(?:status code|HTTP status) ([1-5][0-9]{2})",raw))): print("DEPENDENCY_HTTP_STATUS",status)

for task in list(dict.fromkeys(re.findall(r"(?:Execution failed for task '|> Task )(:[A-Za-z0-9:_-]+)(?:'| FAILED)",raw)))[:8]:
    print("FAILED_TASK",task)
for line in raw.splitlines():
    m=re.search(r"(app/src/(?:main|test|androidTest)/[A-Za-z0-9_/.-]+\.kt)(?::([0-9]+):([0-9]+)|:\s*\(([0-9]+),\s*([0-9]+)\))",line)
    if m:
        print("KOTLIN_SOURCE",m.group(1),m.group(2) or m.group(4),m.group(3) or m.group(5))
    if re.match(r"\s*(?:Caused by: )?(?:[A-Za-z0-9_.]+\.)?[A-Za-z0-9_$]+(?:Exception|Error):",line):
        typ=re.match(r"\s*(?:Caused by: )?([A-Za-z0-9_.$]+(?:Exception|Error)):",line)
        if typ: print("GRADLE_EXCEPTION_TYPE",typ.group(1))

for path in pathlib.Path("app/build/test-results/testDebugUnitTest").glob("TEST-*.xml"):
    for case in ET.parse(path).getroot().findall("testcase"):
        failure=case.find("failure")
        if failure is None: continue
        print("TEST_FAILURE",case.attrib.get("name"),failure.attrib.get("type"))
        for line in (failure.text or "").splitlines():
            m=re.search(r'at (com\.elementeracoast\.app\.[A-Za-z0-9_.$]+\([A-Za-z0-9_.]+:[0-9]+\))',line)
            if m: print("TEST_FRAME",m.group(1))
