package legend.game.combat.trellis;

import java.io.IOException;
import java.nio.file.Path;

/** Desktop half of {@link TrellisMeshData}: the LWJGL Assimp GLB import (left out of the Android build). */
public final class TrellisGlbImport {
  private TrellisGlbImport() { }

  /** Counts must come from a separately hash-verified derivative manifest. */
  public static TrellisMeshData importGlb(final Path file, final int expectedVertices, final int expectedFaces) throws IOException {
    final var scene=org.lwjgl.assimp.Assimp.aiImportFile(file.toAbsolutePath().toString(),0);
    if(scene==null) throw new IOException(org.lwjgl.assimp.Assimp.aiGetErrorString());
    try {
      if(scene.mNumMeshes()!=1) throw new IOException("Expected approved single mesh");
      final var mesh=org.lwjgl.assimp.AIMesh.create(scene.mMeshes().get(0));
      if(mesh.mNumVertices()!=expectedVertices || mesh.mNumFaces()!=expectedFaces || mesh.mNumBones()!=0
        || mesh.mNormals()==null || mesh.mTextureCoords(0)==null) throw new IOException("Unexpected approved mesh structure");
      float[] vertices=new float[mesh.mNumVertices()*16];
      int[] indices=new int[mesh.mNumFaces()*3];
      float minY=Float.POSITIVE_INFINITY,maxY=Float.NEGATIVE_INFINITY;
      for(int i=0;i<mesh.mNumVertices();i++) {
        var p=mesh.mVertices().get(i);var n=mesh.mNormals().get(i);var uv=mesh.mTextureCoords(0).get(i);
        int o=i*16;
        vertices[o]=TrellisMeshData.finite(p.x());vertices[o+1]=TrellisMeshData.finite(p.y());vertices[o+2]=TrellisMeshData.finite(p.z());
        vertices[o+4]=TrellisMeshData.finite(n.x());vertices[o+5]=TrellisMeshData.finite(n.y());vertices[o+6]=TrellisMeshData.finite(n.z());
        // Assimp's glTF importer flips V. Restore glTF's image convention, as Tides does.
        vertices[o+7]=TrellisMeshData.finite(uv.x());vertices[o+8]=TrellisMeshData.finite(1.0f-uv.y());
        vertices[o+9]=3<<7;
        for(int c=11;c<15;c++) vertices[o+c]=1;
        vertices[o+15]=2;
        minY=Math.min(minY,p.y());maxY=Math.max(maxY,p.y());
      }
      for(int i=0;i<mesh.mNumFaces();i++) {
        var face=mesh.mFaces().get(i);
        if(face.mNumIndices()!=3) throw new IOException("Nontriangle in approved mesh");
        for(int j=0;j<3;j++) indices[i*3+j]=face.mIndices().get(j);
      }
      return new TrellisMeshData(vertices,indices,minY,maxY);
    } finally { org.lwjgl.assimp.Assimp.aiReleaseImport(scene); }
  }
}
