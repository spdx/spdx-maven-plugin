import groovy.json.JsonSlurper

File spdxFile = new File( basedir, "target/site/org.spdx.it_simple-aggregate-it-1.0-SNAPSHOT.spdx.json" );

assert spdxFile.isFile()

// The build plugins of all modules are included, but each of them only once
def spdx = new JsonSlurper().parse( spdxFile )
def names = spdx.packages.collectEntries { [ it.SPDXID, it.name ] }
def buildTools = spdx.relationships.findAll { it.relationshipType == "BUILD_TOOL_OF" }
def plugins = buildTools.collect { names[it.spdxElementId] }

assert buildTools.every { names[it.relatedSpdxElement] == "simple-aggregate-it" }
assert plugins.contains( "Apache Maven JAR Plugin" ) : "Expected the plugins of the module, but found: " + plugins
assert plugins.count( "Apache Maven Compiler Plugin" ) == 1 : "Expected the plugin of both modules once, but found: " + plugins
