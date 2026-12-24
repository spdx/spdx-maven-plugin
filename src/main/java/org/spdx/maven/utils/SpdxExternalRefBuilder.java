package org.spdx.maven.utils;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.List;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.project.MavenProject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spdx.core.InvalidSPDXAnalysisException;
import org.spdx.library.model.v2.ExternalRef;
import org.spdx.library.model.v2.ReferenceType;
import org.spdx.library.model.v2.SpdxDocument;
import org.spdx.library.model.v2.enumerations.ReferenceCategory;

public class SpdxExternalRefBuilder
{

  private static final Logger LOG = LoggerFactory.getLogger( SpdxExternalRefBuilder.class );

  public static Collection<ExternalRef> getDefaultExternalRefs( SpdxDocument spdxDoc, 
                                                                boolean generatePurls, MavenProject project ) {
      ExternalRef generatedPurlExternalRef = 
                      generatePurls ? generatePurlV2ExternalRef( spdxDoc, project ) : null;
    return generatedPurlExternalRef == null ? List.of() : List.of( generatedPurlExternalRef );
  }

  /**
   * @param spdxDoc SPDX document which will hold the external reference
   * @param generatePurls if true, a purl is generated
   * @param artifact Maven dependency artifact the purl identifies
   * @return a collection with the generated purl external reference, or an empty collection
   */
  public static Collection<ExternalRef> getDefaultExternalRefs( SpdxDocument spdxDoc,
                                                                boolean generatePurls, Artifact artifact ) {
      ExternalRef generatedPurlExternalRef =
                      generatePurls ? generatePurlV2ExternalRef( spdxDoc, generatePurl( artifact ) ) : null;
    return generatedPurlExternalRef == null ? List.of() : List.of( generatedPurlExternalRef );
  }

  private static ExternalRef generatePurlV2ExternalRef( SpdxDocument spdxDoc,
                                                      MavenProject project )
  {
    return generatePurlV2ExternalRef( spdxDoc, generatePurl( project ) );
  }

  private static ExternalRef generatePurlV2ExternalRef( SpdxDocument spdxDoc, String purl )
  {
    try
    {
      return spdxDoc.createExternalRef( ReferenceCategory.PACKAGE_MANAGER, 
                                        new ReferenceType( "http://spdx.org/rdf/references/purl" ),
                                        purl, null );
    }
    catch ( InvalidSPDXAnalysisException e )
    {
      LOG.warn( "Invalid reference type \"purl\" for generated purl external ref");
      return null;
    }
  }

  public static String generatePurl( MavenProject project )
  {
    return generatePurl( project.getGroupId(), project.getArtifactId(), project.getVersion() );
  }

  /**
   * @param artifact Maven dependency artifact
   * @return the purl of the artifact itself, not of the project that depends on it
   */
  public static String generatePurl( Artifact artifact )
  {
    return generatePurl( artifact.getGroupId(), artifact.getArtifactId(), artifact.getBaseVersion() );
  }

  private static String generatePurl( String groupId, String artifactId, String version )
  {
    return "pkg:maven/" + groupId + "/"
        + URLEncoder.encode( artifactId, StandardCharsets.UTF_8 )
        + ( version == null ? "" : "@" + version );
  }

}
