package org.spdx.maven;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.apache.maven.artifact.repository.ArtifactRepository;
import org.apache.maven.artifact.repository.ArtifactRepositoryPolicy;
import org.apache.maven.artifact.repository.MavenArtifactRepository;
import org.apache.maven.artifact.repository.layout.DefaultRepositoryLayout;
import org.apache.maven.execution.DefaultMavenExecutionRequest;
import org.apache.maven.execution.DefaultMavenExecutionResult;
import org.apache.maven.execution.MavenExecutionRequest;
import org.apache.maven.execution.MavenExecutionResult;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.model.Plugin;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.testing.AbstractMojoTestCase;
import org.apache.maven.project.MavenProject;
import org.apache.maven.project.ProjectBuilder;
import org.apache.maven.project.ProjectBuildingRequest;
import org.apache.maven.repository.internal.MavenRepositorySystemUtils;
import org.eclipse.aether.DefaultRepositorySystemSession;
import org.eclipse.aether.RepositorySystem;
import org.eclipse.aether.RepositorySystemSession;
import org.eclipse.aether.impl.DefaultServiceLocator;
import org.eclipse.aether.repository.LocalRepository;
import org.eclipse.aether.repository.LocalRepositoryManager;
import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.spdx.core.DefaultModelStore;
import org.spdx.core.InvalidSPDXAnalysisException;
import org.spdx.jacksonstore.MultiFormatStore;
import org.spdx.jacksonstore.MultiFormatStore.Format;
import org.spdx.library.ModelCopyManager;
import org.spdx.library.SpdxModelFactory;
import org.spdx.library.model.v2.ExternalRef;
import org.spdx.library.model.v2.Relationship;
import org.spdx.library.model.v2.SpdxConstantsCompatV2;
import org.spdx.library.model.v2.SpdxDocument;
import org.spdx.library.model.v2.SpdxElement;
import org.spdx.library.model.v2.SpdxPackage;
import org.spdx.library.model.v2.enumerations.RelationshipType;
import org.spdx.library.model.v2.license.AnyLicenseInfo;
import org.spdx.spdxRdfStore.RdfStore;
import org.spdx.storage.ISerializableModelStore;
import org.spdx.storage.simple.InMemSpdxStore;

public class TestWithSessionSpdxV2Mojo extends AbstractMojoTestCase
{

  private static final String UNIT_TEST_RESOURCE_DIR = "target/test-classes/unit/spdx-maven-plugin-test";
  
  @Before
  protected void setUp() throws Exception
  {
      super.setUp();
      SpdxModelFactory.init();
      DefaultModelStore.initialize(new InMemSpdxStore(), "http://default/namespace", new ModelCopyManager());
  }

  @After
  protected void tearDown() throws Exception
  {
      super.tearDown();
  }

  @Test
  public void testDependencies() throws Exception
  {
    File pom = new File( getBasedir(), UNIT_TEST_RESOURCE_DIR + "/json-pom-dependencies.xml" );
    SpdxDocument result = runMojoWithPom( pom );

    Set<String> packages = new HashSet<>();
    Set<String> relationships = new HashSet<>();
    SpdxModelFactory.getSpdxObjects( result.getModelStore(), result.getCopyManager(), SpdxConstantsCompatV2.CLASS_SPDX_PACKAGE, null, result.getIdPrefix() )
        .forEach( ( element ) -> {
          SpdxPackage pkg = (SpdxPackage) element;
          try
          {
            packages.add( pkg.getName().get() );

            for ( Relationship rel : pkg.getRelationships() )
            {
              relationships.add( pkg.getName().get() + "->" + rel.getRelatedSpdxElement().get().getName().get() );
            }
          }
          catch ( InvalidSPDXAnalysisException e )
          {
            throw new RuntimeException( e );
          }
        });

    assertTrue( packages.contains( "org.spdx:spdx-maven-plugin-test" ) );
    assertTrue( packages.contains( "junit" ) );
    assertTrue( packages.contains( "hamcrest-core" ) || packages.contains( "org.hamcrest:hamcrest-core" ) );
    assertTrue( relationships.contains( "org.spdx:spdx-maven-plugin-test->junit" ) );
    assertTrue( relationships.contains( "junit->hamcrest-core" ) || relationships.contains( "junit->org.hamcrest:hamcrest-core" ) );
  }

  @Test
  public void testDependenciesExclTestScope() throws Exception
  {
    File pom = new File( getBasedir(), UNIT_TEST_RESOURCE_DIR + "/json-pom-dependencies-excl-test.xml" );
    SpdxDocument result = runMojoWithPom( pom );

    Set<String> packages = new HashSet<>();
    Set<String> relationships = new HashSet<>();
    SpdxModelFactory.getSpdxObjects( result.getModelStore(), result.getCopyManager(), SpdxConstantsCompatV2.CLASS_SPDX_PACKAGE, null, result.getIdPrefix() )
        .forEach( ( element ) -> {
          SpdxPackage pkg = (SpdxPackage) element;
          try
          {
            packages.add( pkg.getName().get() );

            for ( Relationship rel : pkg.getRelationships() )
            {
              relationships.add( pkg.getName().get() + "->" + rel.getRelatedSpdxElement().get().getName().get() );
            }
          }
          catch ( InvalidSPDXAnalysisException e )
          {
            throw new RuntimeException( e );
          }
        });

    assertTrue( packages.contains( "org.spdx:spdx-maven-plugin-test" ) );
    assertFalse( packages.contains( "junit" ) );
    assertFalse( packages.contains( "hamcrest-core" ) || packages.contains( "org.hamcrest:hamcrest-core" ) );
  }

  @Test
  public void testInvalidSpdxFailsTheBuild() throws Exception
  {
    File pom = new File( getBasedir(), UNIT_TEST_RESOURCE_DIR + "/json-pom-dependencies.xml" );
    CreateSpdxMojo mojo = (CreateSpdxMojo) lookupConfiguredMojo( readMavenProject( pom ), "createSPDX" );
    setVariableValueToObject( mojo, "licenseConcluded", "LicenseRef-NotDeclared" ); // no license text, fails verify
    try
    {
      mojo.execute();
      fail( "Invalid SPDX document did not fail like it should" );
    }
    catch ( MojoExecutionException e )
    {
      assertTrue( e.getMessage().startsWith( "The following errors were found in the SPDX file" ) );
      assertTrue( e.getMessage().contains( "LicenseRef-NotDeclared" ) );
    }
  }

  @Test
  public void testInvalidSpdxOnlyWarnsWhenNotFailing() throws Exception
  {
    File pom = new File( getBasedir(), UNIT_TEST_RESOURCE_DIR + "/json-pom-dependencies.xml" );
    CreateSpdxMojo mojo = (CreateSpdxMojo) lookupConfiguredMojo( readMavenProject( pom ), "createSPDX" );
    setVariableValueToObject( mojo, "licenseConcluded", "LicenseRef-NotDeclared" ); // no license text, would fail verify
    setVariableValueToObject( mojo, "failOnInvalidSpdx", false );
    mojo.execute(); // only logs a warning, does not throw
  }

  @Test
  public void testDeprecatedLicenseOnlyWarns() throws Exception
  {
    File pom = new File( getBasedir(), UNIT_TEST_RESOURCE_DIR + "/json-pom-dependencies.xml" );
    CreateSpdxMojo mojo = (CreateSpdxMojo) lookupConfiguredMojo( readMavenProject( pom ), "createSPDX" );
    setVariableValueToObject( mojo, "licenseConcluded", "LGPL-2.1" ); // deprecated license ID
    mojo.execute(); // only logs a warning, does not throw
  }

  @Test
  public void testLicenseSetInSourceFile() throws Exception
  {
    // "SPDX-License-Identifier: Apache-2.0 OR MIT" is a license set, which license info from files can't hold
    File pom = new File( getBasedir(), UNIT_TEST_RESOURCE_DIR + "/json-pom-dependencies.xml" );
    MavenProject project = readMavenProject( pom );
    project.getCompileSourceRoots().clear();
    project.getCompileSourceRoots().add( new File( getBasedir(), UNIT_TEST_RESOURCE_DIR + "/license-set-src" ).getAbsolutePath() );
    project.getTestCompileSourceRoots().clear();
    project.getResources().clear();
    SpdxDocument result = runMojoWithProject( project );

    Set<String> licenses = new HashSet<>();
    for ( SpdxElement described : result.getDocumentDescribes() )
    {
      for ( AnyLicenseInfo license : ( (SpdxPackage) described ).getLicenseInfoFromFiles() )
      {
        licenses.add( license.toString() );
      }
    }
    assertTrue( licenses.contains( "Apache-2.0" ) );
    assertTrue( licenses.contains( "MIT" ) );
  }

  @Test
  public void testCompileDependencyUnderExcludedTestScope() throws Exception
  {
    // maven-resolver-api is a compile dependency through maven-resolver-util, but Maven places it under the test-scoped
    // maven-resolver-spi
    File pom = new File( getBasedir(), UNIT_TEST_RESOURCE_DIR + "/json-pom-dependencies-test-subtree.xml" );
    SpdxDocument result = runMojoWithPom( pom );

    Set<String> packages = new HashSet<>();
    Set<String> relationships = new HashSet<>();
    SpdxModelFactory.getSpdxObjects( result.getModelStore(), result.getCopyManager(), SpdxConstantsCompatV2.CLASS_SPDX_PACKAGE, null, result.getIdPrefix() )
        .forEach( ( element ) -> {
          SpdxPackage pkg = (SpdxPackage) element;
          try
          {
            packages.add( pkg.getName().get() );

            for ( Relationship rel : pkg.getRelationships() )
            {
              relationships.add( pkg.getName().get() + "->" + rel.getRelatedSpdxElement().get().getName().get() );
            }
          }
          catch ( InvalidSPDXAnalysisException e )
          {
            throw new RuntimeException( e );
          }
        });

    assertFalse( packages.contains( "maven-resolver-spi" ) || packages.contains( "org.apache.maven.resolver:maven-resolver-spi" ) );
    assertTrue( packages.contains( "maven-resolver-util" ) || packages.contains( "org.apache.maven.resolver:maven-resolver-util" ) );
    assertTrue( packages.contains( "maven-resolver-api" ) || packages.contains( "org.apache.maven.resolver:maven-resolver-api" ) );
    // maven-resolver-api is attached to the project, the nearest included parent
    assertTrue( relationships.contains( "org.spdx:spdx-maven-plugin-test->maven-resolver-api" )
        || relationships.contains( "org.spdx:spdx-maven-plugin-test->org.apache.maven.resolver:maven-resolver-api" ) );
  }

  @Test
  public void testBuildPlugins() throws Exception
  {
    File pom = new File( getBasedir(), UNIT_TEST_RESOURCE_DIR + "/json-pom-dependencies.xml" );
    MavenProject project = readMavenProject( pom );
    Plugin withoutVersion = new Plugin();
    withoutVersion.setGroupId( "org.spdx" );
    withoutVersion.setArtifactId( "plugin-without-version" );
    project.getBuild().addPlugin( withoutVersion );
    SpdxDocument result = runMojoWithProject( project );

    List<String> buildTools = new ArrayList<>();
    SpdxModelFactory.getSpdxObjects( result.getModelStore(), result.getCopyManager(), SpdxConstantsCompatV2.CLASS_SPDX_PACKAGE, null, result.getIdPrefix() )
        .forEach( ( element ) -> {
          SpdxPackage pkg = (SpdxPackage) element;
          try
          {
            for ( Relationship rel : pkg.getRelationships() )
            {
              if ( rel.getRelationshipType() == RelationshipType.BUILD_TOOL_OF )
              {
                assertEquals( "org.spdx:spdx-maven-plugin-test", rel.getRelatedSpdxElement().get().getName().get() );
                assertEquals( !"org.spdx:plugin-without-version".equals( pkg.getName().get() ), pkg.getVersionInfo().isPresent() );
                for ( ExternalRef purl : pkg.getExternalRefs() )
                {
                  buildTools.add( purl.getReferenceLocator() );
                }
              }
            }
          }
          catch ( InvalidSPDXAnalysisException e )
          {
            throw new RuntimeException( e );
          }
        });

    List<String> plugins = new ArrayList<>();
    for ( Plugin plugin : project.getBuildPlugins() )
    {
      plugins.add( "pkg:maven/" + plugin.getGroupId() + "/" + plugin.getArtifactId() + ( plugin.getVersion() == null ? "" : "@" + plugin.getVersion() ) );
    }
    assertTrue( plugins.contains( "pkg:maven/org.spdx/plugin-without-version" ) );
    assertTrue( plugins.stream().anyMatch( purl -> purl.contains( "/maven-compiler-plugin@" ) ) );
    Collections.sort( plugins );
    Collections.sort( buildTools );
    assertEquals( plugins, buildTools );
  }

  // -- Configure mojo loader

  private SpdxDocument runMojoWithPom( File pom ) throws Exception
  {
    return runMojoWithProject( readMavenProject( pom ) );
  }

  private SpdxDocument runMojoWithProject( MavenProject project ) throws Exception
  {
    CreateSpdxMojo mojo = (CreateSpdxMojo) lookupConfiguredMojo( project, "createSPDX" );
    mojo.execute();

    File artifactFile = (File) getVariableValueFromObject( mojo, "spdxFile" );
    assertTrue( artifactFile.exists() );
    String outputFormat = (String) getVariableValueFromObject( mojo, "outputFormat" );
    ISerializableModelStore modelStore = buildModelStore( outputFormat );
    try ( InputStream is = new FileInputStream( artifactFile.getAbsolutePath() ) )
    {
      return (SpdxDocument)modelStore.deSerialize( is, false );
    }
  }

  private ISerializableModelStore buildModelStore( String outputFormat )
  {
    switch ( outputFormat )
    {
      case "JSON":
        return new MultiFormatStore( new InMemSpdxStore(), Format.JSON );
      case "RDF/XML":
        return new RdfStore();
      default:
        throw new IllegalArgumentException( "Unknown output format " + outputFormat );
    }
  }

  @Override
  protected MavenSession newMavenSession( MavenProject project )
  {
    MavenExecutionRequest request = new DefaultMavenExecutionRequest();
    MavenExecutionResult result = new DefaultMavenExecutionResult();

    MavenSession session = new MavenSession( getContainer(), createRepositorySystemSession(), request, result );
    session.setCurrentProject( project );
    session.setProjects( List.of( project ) );
    session.getRequest().setLocalRepository(createLocalArtifactRepository());
    return session;
  }

  private RepositorySystemSession createRepositorySystemSession() {
    DefaultServiceLocator locator = MavenRepositorySystemUtils.newServiceLocator();
    RepositorySystem repositorySystem = locator.getService( RepositorySystem.class );

    // Reuse the build's local repository (set by Surefire), so that the tests do not download their dependencies again.
    // The "simple" type accepts any artifact in it, whichever remote repository or Maven version it came from.
    LocalRepository localRepo = new LocalRepository( new File( System.getProperty( "localRepository",
        System.getProperty( "user.home" ) + "/.m2/repository" ) ), "simple" );

    DefaultRepositorySystemSession session = MavenRepositorySystemUtils.newSession();
    LocalRepositoryManager lrm = repositorySystem.newLocalRepositoryManager( session, localRepo );
    session.setLocalRepositoryManager( lrm );

    return session;
  }

  private ArtifactRepository createLocalArtifactRepository() {
    try {
      return new MavenArtifactRepository(
          "local",
          Files.createTempDirectory( "tmpDirPrefix" ).toString(),
          new DefaultRepositoryLayout(),
          new ArtifactRepositoryPolicy( true, ArtifactRepositoryPolicy.UPDATE_POLICY_ALWAYS, ArtifactRepositoryPolicy.CHECKSUM_POLICY_IGNORE ),
          new ArtifactRepositoryPolicy( true, ArtifactRepositoryPolicy.UPDATE_POLICY_ALWAYS, ArtifactRepositoryPolicy.CHECKSUM_POLICY_IGNORE )
      );
    }
    catch ( IOException e )
    {
      throw new RuntimeException(e);
    }
  }

  private MavenProject readMavenProject( File pom )
      throws Exception
  {
    MavenExecutionRequest request = new DefaultMavenExecutionRequest();
    request.setBaseDirectory( new File( getBasedir() ) );
    ProjectBuildingRequest configuration = request.getProjectBuildingRequest();
    configuration.setResolveDependencies( true );
    configuration.setLocalRepository( createLocalArtifactRepository() );
    configuration.setRepositorySession( createRepositorySystemSession() );
    MavenProject project = lookup( ProjectBuilder.class ).build( pom, configuration ).getProject();
    Assert.assertNotNull( project );
    return project;
  }

}
