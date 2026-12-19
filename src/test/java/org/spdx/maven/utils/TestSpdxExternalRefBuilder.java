package org.spdx.maven.utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.net.URI;
import java.util.Collection;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.artifact.DefaultArtifact;
import org.apache.maven.artifact.handler.DefaultArtifactHandler;
import org.apache.maven.project.MavenProject;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.spdx.core.DefaultModelStore;
import org.spdx.library.ModelCopyManager;
import org.spdx.library.SpdxModelFactory;
import org.spdx.library.model.v2.ExternalRef;
import org.spdx.library.model.v3_0_1.core.ExternalIdentifier;
import org.spdx.maven.OutputFormat;
import org.spdx.storage.simple.InMemSpdxStore;

/**
 * Tests that the purl of a dependency's fallback SPDX package identifies the dependency, not the documented project
 */
public class TestSpdxExternalRefBuilder
{
    private static final String PURL_REF_TYPE = "http://spdx.org/rdf/references/purl";

    @BeforeClass
    public static void setUpBeforeClass() throws Exception
    {
        SpdxModelFactory.init();
    }

    @Before
    public void setUp() throws Exception
    {
        DefaultModelStore.initialize( new InMemSpdxStore(), "http://default/namespace", new ModelCopyManager() );
    }

    private static Artifact dependencyArtifact()
    {
        return new DefaultArtifact( "xml-resolver", "xml-resolver", "1.2", "compile", "jar", null,
                                    new DefaultArtifactHandler( "jar" ) );
    }

    private static MavenProject documentedProject()
    {
        MavenProject project = new MavenProject();
        project.setGroupId( "example" );
        project.setArtifactId( "purl-repro" );
        project.setVersion( "1.0" );
        return project;
    }

    @Test
    public void testGeneratePurlFromArtifact()
    {
        assertEquals( "pkg:maven/xml-resolver/xml-resolver@1.2", SpdxExternalRefBuilder.generatePurl( dependencyArtifact() ) );
        assertEquals( "pkg:maven/example/purl-repro@1.0", SpdxExternalRefBuilder.generatePurl( documentedProject() ) );
    }

    @Test
    public void testV2ExternalRefsOfArtifact() throws Exception
    {
        MavenProject project = documentedProject();
        File spdxFile = File.createTempFile( "testV2ExternalRefsOfArtifact", ".spdx" );
        SpdxV2DocumentBuilder documentBuilder = new SpdxV2DocumentBuilder(
                project, false, spdxFile, URI.create( "http://spdx.org/spdxpackages/example_purl-repro-1.0" ), OutputFormat.JSON );
        Collection<ExternalRef> refs = SpdxExternalRefBuilder.getDefaultExternalRefs(
                documentBuilder.getSpdxDoc(), true, dependencyArtifact() );
        assertEquals( 1, refs.size() );
        ExternalRef ref = refs.iterator().next();
        assertEquals( "pkg:maven/xml-resolver/xml-resolver@1.2", ref.getReferenceLocator() );
        assertTrue( ref.getReferenceType().getIndividualURI().equals( PURL_REF_TYPE ) );
        assertTrue( SpdxExternalRefBuilder.getDefaultExternalRefs( documentBuilder.getSpdxDoc(), false, dependencyArtifact() ).isEmpty() );
    }

    @Test
    public void testV3ExternalIdentifiersOfArtifact() throws Exception
    {
        MavenProject project = documentedProject();
        File spdxFile = File.createTempFile( "testV3ExternalIdentifiersOfArtifact", ".spdx" );
        SpdxV3DocumentBuilder documentBuilder = new SpdxV3DocumentBuilder(
                project, false, spdxFile, URI.create( "http://spdx.org/spdxpackages/example_purl-repro-1.0" ), OutputFormat.JSON_LD );
        Collection<ExternalIdentifier> ids = SpdxExternalIdBuilder.getDefaultExternalIdentifiers(
                documentBuilder.getSpdxDoc(), true, dependencyArtifact() );
        assertEquals( 1, ids.size() );
        assertEquals( "pkg:maven/xml-resolver/xml-resolver@1.2", ids.iterator().next().getIdentifier() );
    }
}
