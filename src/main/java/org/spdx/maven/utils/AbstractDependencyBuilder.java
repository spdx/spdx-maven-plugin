/**
 * SPDX-License-Identifier: Apache-2.0
 * Copyright (c) 2024 Source Auditor Inc.
 */
package org.spdx.maven.utils;

import java.io.File;
import java.text.DateFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import javax.annotation.Nullable;

import org.apache.maven.artifact.Artifact;
import org.apache.maven.artifact.repository.ArtifactRepository;
import org.apache.maven.artifact.resolver.filter.ArtifactFilter;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.project.MavenProject;
import org.apache.maven.project.ProjectBuilder;
import org.apache.maven.shared.dependency.graph.DependencyNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spdx.core.CoreModelObject;
import org.spdx.core.InvalidSPDXAnalysisException;
import org.spdx.core.SpdxCoreConstants.SpdxMajorVersion;
import org.spdx.library.model.v2.SpdxConstantsCompatV2;
import org.spdx.maven.OutputFormat;

/**
 * Contains information about package dependencies collected from the Maven dependencies.
 * <p>
 * Subclasses implement dependency information specific to SPDX spec major versions
 * <p>
 * Not thread safe: the mojos create one builder per execution and only that execution uses it,
 * so the collections it keeps (used dependencies, built repositories) are not synchronized.
 *
 * @author Gary O'Neall
 *
 */
public abstract class AbstractDependencyBuilder
{
    
    protected static final Logger LOG = LoggerFactory.getLogger( AbstractDependencyBuilder.class );
    protected boolean createExternalRefs;
    protected boolean generatePurls;
    protected boolean useArtifactID;
    protected boolean includeTransitiveDependencies;
    private final HashSet<String> usedDependencies = new HashSet<>();
    /**
     * Remote repositories of the projects built for dependencies so far, by artifact coordinates.
     * They include the repositories declared in the dependency's own POM and its parent POMs.
     */
    private final Map<String, List<ArtifactRepository>> builtRepositories = new HashMap<>();
    private ArtifactFilter artifactFilter;
    DateFormat format = new SimpleDateFormat( SpdxConstantsCompatV2.SPDX_DATE_FORMAT );

    /**
     * @param createExternalRefs if true, create external references for dependencies
     * @param generatePurls if true, generate a Package URL and include as an external identifier for the dependencies
     * @param useArtifactID if true, use the artifact ID for the name of the dependency package, otherwise use the Maven configured project name
     * @param includeTransitiveDependencies If true, include transitive dependencies, otherwise include only direct dependencies
     */
    public AbstractDependencyBuilder( boolean createExternalRefs, boolean generatePurls, 
                                          boolean useArtifactID, boolean includeTransitiveDependencies )
    {
        this.createExternalRefs = createExternalRefs;
        this.generatePurls = generatePurls;
        this.useArtifactID = useArtifactID;
        this.includeTransitiveDependencies = includeTransitiveDependencies;
    }

    /**
     * Adds information about Maven dependencies to the list of SPDX Dependencies
     * 
     * @param mavenProjectBuilder project builder for the repo containing the POM file
     * @param session Maven session for building the project
     * @param mavenProject Maven project
     * @param node Dependency node which contains all the dependencies
     * @param pkg SPDX Package to attach the dependencies to
     * @throws InvalidSPDXAnalysisException on errors generating SPDX
     * @throws LicenseMapperException on errors mapping licenses or creating custom licenses
     */
    public void addMavenDependencies( ProjectBuilder mavenProjectBuilder, MavenSession session,
                                                  MavenProject mavenProject, DependencyNode node,
                                                  CoreModelObject pkg ) throws LicenseMapperException, InvalidSPDXAnalysisException
    {
        List<DependencyNode> children = node.getChildren();
        logDependencies( children );
        String name = "";

        for ( DependencyNode childNode : children )
        {
            if ( Objects.nonNull( artifactFilter ) && !artifactFilter.include( childNode.getArtifact() ) )
            {
                // Maven can place an included dependency under an excluded one, e.g. a compile
                // dependency that was first reached through a test dependency
                if ( includeTransitiveDependencies )
                {
                    addMavenDependencies( mavenProjectBuilder, session, mavenProject, childNode, pkg );
                }
                continue;
            }
            name = String.format( "%s:%s:%s", childNode.getArtifact().getGroupId(),
                    childNode.getArtifact().getArtifactId(), childNode.getArtifact().getVersion() );
            //To keep the repetition-check at O(1)
            if ( usedDependencies.add( name ) )
            {
                addMavenDependency( pkg, childNode, mavenProjectBuilder, session, mavenProject );
            }
            else
            {
                LOG.info( "Duplicate dependency occurred for " + name );
            }
        }
    }
    
    private static String coordinates( Artifact artifact )
    {
        return artifact.getGroupId() + ":" + artifact.getArtifactId() + ":" + artifact.getVersion();
    }

    /**
     * Remember the repositories of a dependency's project, so the dependencies below it can be read from them
     * @param artifact dependency artifact the project was built for
     * @param dependencyProject project built from the dependency's POM
     */
    protected void rememberRepositories( Artifact artifact, MavenProject dependencyProject )
    {
        List<ArtifactRepository> repositories = dependencyProject.getRemoteArtifactRepositories();
        if ( Objects.nonNull( repositories ) )
        {
            builtRepositories.put( coordinates( artifact ), new ArrayList<>( repositories ) );
        }
    }

    /**
     * Repositories to read a dependency's POM from. A dependency can come from a repository that only a POM
     * higher up its dependency trail declares, so these are the project's repositories followed by the
     * repositories of the dependencies above it, outermost first.
     * @param node dependency node to read the POM for
     * @param mavenProject Maven project being documented
     * @return the repositories, without repeating a repository ID
     */
    protected List<ArtifactRepository> repositoriesFor( DependencyNode node, MavenProject mavenProject )
    {
        Map<String, ArtifactRepository> retval = new LinkedHashMap<>();
        addRepositories( retval, mavenProject.getRemoteArtifactRepositories() );
        List<DependencyNode> trail = new ArrayList<>();
        for ( DependencyNode ancestor = node.getParent(); ancestor != null; ancestor = ancestor.getParent() )
        {
            trail.add( ancestor );
        }
        Collections.reverse( trail );
        for ( DependencyNode ancestor : trail )
        {
            if ( Objects.nonNull( ancestor.getArtifact() ) )
            {
                addRepositories( retval, builtRepositories.get( coordinates( ancestor.getArtifact() ) ) );
            }
        }
        return new ArrayList<>( retval.values() );
    }

    private static void addRepositories( Map<String, ArtifactRepository> target,
                                         @Nullable List<ArtifactRepository> repositories )
    {
        if ( Objects.isNull( repositories ) )
        {
            return;
        }
        for ( ArtifactRepository repository : repositories )
        {
            target.putIfAbsent( repository.getId(), repository );
        }
    }

    /**
     * @param artifactFilter filter for the dependencies to include, or null to include all dependencies
     */
    public void setArtifactFilter( @Nullable ArtifactFilter artifactFilter )
    {
        this.artifactFilter = artifactFilter;
    }

    abstract void addMavenDependency( CoreModelObject parentPackage, DependencyNode dependencyNode, 
                                       ProjectBuilder mavenProjectBuilder,
                                       MavenSession session, MavenProject mavenProject )
         throws LicenseMapperException, InvalidSPDXAnalysisException;
    

    /**
     * Converts an artifact file to an SPDX file
     *
     * @param file input file
     * @param versionFilter Optional (nullable) version - if present, only return file formats that support the filter version
     * @return SPDX file using the SPDX naming conventions if it exists, otherwise return null
     */
    protected @Nullable File artifactFileToSpdxFile( @Nullable File file, @Nullable SpdxMajorVersion versionFilter )
    {
        if ( Objects.isNull( file ) )
        {
            return null;
        }
        for ( OutputFormat of: OutputFormat.values() )
        {
            if ( versionFilter == null || versionFilter.equals( of.getSpecVersion() ))
            {
                File retval = getFileWithDifferentType( file, of.getFileType() );
                if ( retval.exists() )  {
                    return retval;
                }
            }
        }
        return null;
    }

    /**
     * Convert a file to a different type (e.g. file.txt -> file.rdf with a type rdf parameter)
     *
     * @param file Input file
     * @param type Type to change to
     * @return New file type with only the type changed
     */
    private File getFileWithDifferentType( File file, String type )
    {
        String filePath = file.getAbsolutePath();
        int indexOfDot = filePath.lastIndexOf( '.' );
        if ( indexOfDot > 0 )
        {
            filePath = filePath.substring( 0, indexOfDot + 1 );
        }
        filePath = filePath + type;
        return new File( filePath );
    }
    
    private void logDependencies( List<DependencyNode> dependencies )
    {
        if ( !LOG.isDebugEnabled() )
        {
            return;
        }
        LOG.debug( "Dependencies:" );
        if ( dependencies == null )
        {
            LOG.debug( "\tNull dependencies" );
            return;
        }
        if ( dependencies.isEmpty() )
        {
            LOG.debug( "\tZero dependencies" );
            return;
        }
        for ( DependencyNode node : dependencies )
        {
            Artifact dependency = node.getArtifact();
            String filePath = dependency.getFile() != null ? dependency.getFile().getAbsolutePath() : "[NONE]";
            String scope = dependency.getScope() != null ? dependency.getScope() : "[NONE]";
            LOG.debug( "ArtifactId: {}, file path: {}, Scope: {}", dependency.getArtifactId(), filePath, scope );
        }
    }
    
    /**
     * Make an external document reference ID valid by replacing any invalid characters with dashes
     *
     * @param externalRefId ID for external reference
     * @return valid external ref ID
     */
    protected String fixExternalRefId( String externalRefId )
    {
        StringBuilder sb = new StringBuilder();
        for ( int i = 0; i < externalRefId.length(); i++ )
        {
            if ( validExternalRefIdChar( externalRefId.charAt( i ) ) )
            {
                sb.append( externalRefId.charAt( i ) );
            }
            else
            {
                sb.append( "-" );
            }
        }
        return sb.toString();
    }
    
    /**
     * @param ch character to test
     * @return true if the character is valid for use in an External Reference ID
     */
    private boolean validExternalRefIdChar( char ch )
    {
        return ( ( ch >= 'a' && ch <= 'z' ) || ( ch >= 'A' && ch <= 'Z' ) || ( ch >= '0' && ch <= '9' ) || ch == '.' || ch == '-' );
    }

}
