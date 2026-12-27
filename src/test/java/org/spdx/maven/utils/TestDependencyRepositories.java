package org.spdx.maven.utils;

import static org.junit.Assert.assertEquals;

import java.io.File;
import java.lang.reflect.Proxy;
import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.maven.artifact.Artifact;
import org.apache.maven.artifact.DefaultArtifact;
import org.apache.maven.artifact.handler.DefaultArtifactHandler;
import org.apache.maven.artifact.repository.ArtifactRepository;
import org.apache.maven.artifact.repository.MavenArtifactRepository;
import org.apache.maven.artifact.repository.layout.DefaultRepositoryLayout;
import org.apache.maven.execution.DefaultMavenExecutionRequest;
import org.apache.maven.execution.DefaultMavenExecutionResult;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.project.MavenProject;
import org.apache.maven.project.ProjectBuilder;
import org.apache.maven.project.ProjectBuildingRequest;
import org.apache.maven.project.ProjectBuildingResult;
import org.apache.maven.shared.dependency.graph.DependencyNode;
import org.apache.maven.shared.dependency.graph.internal.DefaultDependencyNode;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.spdx.core.DefaultModelStore;
import org.spdx.library.ModelCopyManager;
import org.spdx.library.SpdxModelFactory;
import org.spdx.library.model.v2.SpdxPackage;
import org.spdx.library.model.v2.license.SpdxNoAssertionLicense;
import org.spdx.maven.OutputFormat;
import org.spdx.storage.simple.InMemSpdxStore;

/**
 * A dependency's POM can come from a repository that only a POM higher up its dependency trail declares (Issue 295).
 * The dependency POMs are read through a stub project builder, so no repository is contacted.
 */
public class TestDependencyRepositories
{
    private static final String PARENT_ONLY_REPOSITORY = "declared-by-parent";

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

    private static ArtifactRepository repository( String id )
    {
        return new MavenArtifactRepository( id, "https://" + id + ".example.org/maven2",
                new DefaultRepositoryLayout(), null, null );
    }

    private static Artifact artifact( String artifactId )
    {
        return new DefaultArtifact( "org.example", artifactId, "1.0", "compile", "jar", null,
                new DefaultArtifactHandler( "jar" ) );
    }

    private static MavenProject project( String artifactId, ArtifactRepository... repositories )
    {
        MavenProject retval = new MavenProject();
        retval.setGroupId( "org.example" );
        retval.setArtifactId( artifactId );
        retval.setVersion( "1.0" );
        retval.setRemoteArtifactRepositories( new ArrayList<>( Arrays.asList( repositories ) ) );
        return retval;
    }

    /**
     * Stub project builder that records the repositories each dependency's POM was requested with.
     * The POM of "parent" declares {@link #PARENT_ONLY_REPOSITORY}, the other POMs declare nothing.
     */
    private static ProjectBuilder stubProjectBuilder( Map<String, List<String>> requestedRepositories )
    {
        return (ProjectBuilder) Proxy.newProxyInstance( TestDependencyRepositories.class.getClassLoader(),
                new Class<?>[] { ProjectBuilder.class }, ( proxy, method, args ) -> {
                    if ( !"build".equals( method.getName() ) || !( args[0] instanceof Artifact ) )
                    {
                        throw new UnsupportedOperationException( method.getName() );
                    }
                    String artifactId = ( (Artifact) args[0] ).getArtifactId();
                    List<ArtifactRepository> requested = ( (ProjectBuildingRequest) args[1] ).getRemoteRepositories();
                    List<String> ids = new ArrayList<>();
                    for ( ArtifactRepository repository : requested )
                    {
                        ids.add( repository.getId() );
                    }
                    requestedRepositories.put( artifactId, ids );
                    List<ArtifactRepository> declared = new ArrayList<>( requested );
                    if ( "parent".equals( artifactId ) )
                    {
                        declared.add( repository( PARENT_ONLY_REPOSITORY ) );
                    }
                    MavenProject built = project( artifactId );
                    built.setRemoteArtifactRepositories( declared );
                    return Proxy.newProxyInstance( TestDependencyRepositories.class.getClassLoader(),
                            new Class<?>[] { ProjectBuildingResult.class },
                            ( p, m, a ) -> {
                                if ( "getProject".equals( m.getName() ) )
                                {
                                    return built;
                                }
                                throw new UnsupportedOperationException( m.getName() );
                            } );
                } );
    }

    private static MavenSession session()
    {
        return new MavenSession( null, new DefaultMavenExecutionRequest(), new DefaultMavenExecutionResult(),
                Collections.<MavenProject>emptyList() );
    }

    /** root -> parent -> child, and root -> sibling */
    private static DependencyNode dependencyTree( MavenProject root )
    {
        DefaultDependencyNode rootNode = new DefaultDependencyNode( null, artifact( "root" ), null, null, null );
        DefaultDependencyNode parent = new DefaultDependencyNode( rootNode, artifact( "parent" ), null, null, null );
        DefaultDependencyNode child = new DefaultDependencyNode( parent, artifact( "child" ), null, null, null );
        DefaultDependencyNode sibling = new DefaultDependencyNode( rootNode, artifact( "sibling" ), null, null, null );
        parent.setChildren( Collections.<DependencyNode>singletonList( child ) );
        child.setChildren( Collections.<DependencyNode>emptyList() );
        sibling.setChildren( Collections.<DependencyNode>emptyList() );
        rootNode.setChildren( Arrays.<DependencyNode>asList( parent, sibling ) );
        return rootNode;
    }

    private void assertRepositoryTrail( Map<String, List<String>> requested )
    {
        assertEquals( Collections.singletonList( "central" ), requested.get( "parent" ) );
        assertEquals( "a dependency is read from the repositories its parent's POM declares",
                Arrays.asList( "central", PARENT_ONLY_REPOSITORY ), requested.get( "child" ) );
        assertEquals( "a dependency in another subtree does not get them",
                Collections.singletonList( "central" ), requested.get( "sibling" ) );
    }

    @Test
    public void testV2ReadsDependencyFromRepositoriesDeclaredAboveIt() throws Exception
    {
        MavenProject root = project( "root", repository( "central" ) );
        File spdxFile = File.createTempFile( "testV2DependencyRepositories", ".spdx" );
        SpdxV2DocumentBuilder documentBuilder = new SpdxV2DocumentBuilder( root, false, spdxFile,
                URI.create( "http://spdx.org/spdxpackages/testV2DependencyRepositories" ), OutputFormat.JSON );
        SpdxV2DependencyBuilder dependencyBuilder = new SpdxV2DependencyBuilder( documentBuilder, false, false,
                true, true );
        Map<String, List<String>> requested = new LinkedHashMap<>();

        SpdxPackage rootPackage = documentBuilder.getSpdxDoc().createPackage( "SPDXRef-root", "root",
                new SpdxNoAssertionLicense(), "NOASSERTION", new SpdxNoAssertionLicense() )
                .setDownloadLocation( "NOASSERTION" ).setFilesAnalyzed( false ).build();

        dependencyBuilder.addMavenDependencies( stubProjectBuilder( requested ), session(), root,
                dependencyTree( root ), rootPackage );

        assertRepositoryTrail( requested );
    }

    @Test
    public void testV3ReadsDependencyFromRepositoriesDeclaredAboveIt() throws Exception
    {
        MavenProject root = project( "root", repository( "central" ) );
        File spdxFile = File.createTempFile( "testV3DependencyRepositories", ".spdx.jsonld" );
        SpdxV3DocumentBuilder documentBuilder = new SpdxV3DocumentBuilder( root, false, spdxFile,
                URI.create( "http://spdx.org/spdxpackages/testV3DependencyRepositories" ), OutputFormat.JSON_LD );
        SpdxV3DependencyBuilder dependencyBuilder = new SpdxV3DependencyBuilder( documentBuilder, false, false,
                true, true );
        Map<String, List<String>> requested = new LinkedHashMap<>();

        org.spdx.library.model.v3_0_1.software.SpdxPackage rootPackage = documentBuilder.getSpdxDoc()
                .createSpdxPackage( documentBuilder.getSpdxDoc().getIdPrefix() + "root" ).setName( "root" ).build();

        dependencyBuilder.addMavenDependencies( stubProjectBuilder( requested ), session(), root,
                dependencyTree( root ), rootPackage );

        assertRepositoryTrail( requested );
    }
}
