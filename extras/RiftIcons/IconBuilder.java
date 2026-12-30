import java.awt.image.BufferedImage;
import java.awt.Color;
import java.nio.file.*;
import java.util.zip.*;
import javax.imageio.ImageIO;
class IconBuilder {
 public static void main(String[] args)throws Exception{
    String[][] sprites={
      {"....222....","..2233322..",".234444432.",".244333342.",".233222232.",".232343232.",".232343232.","..2322232..","...23332...","....232....",".....2....."},
      {".....4.....","....343....","4...343...4","34.33433.43","34333233343",".332242233.",".232343232.",".222222222.",".444444444.",".233333332.","..........."},
      {"...33333...","..3444443..",".343343343.","34333433343","24444444442",".232343232.","..2324232..","...23432...","....232....",".....2.....","..........."}
    };
    int[][] colors={{0,0x102537,0x207889,0x42d7d2,0xdfffff},{0,0x451924,0xb85b16,0xffb52e,0xfff1a8},{0,0x241241,0x673dc6,0xc17aff,0xfbe9ff}};
    var image=new BufferedImage(39,13,BufferedImage.TYPE_INT_ARGB);
    for(int s=0;s<3;s++)for(int pass=0;pass<2;pass++)for(int y=0;y<11;y++)for(int x=0;x<11;x++){
        char v=sprites[s][y].charAt(x);if(v=='.')continue;
        int n=pass==0?1:0;
        for(int i=-n;i<=n;i++)for(int j=-n;j<=n;j++)image.setRGB(1+s*13+x+i,1+y+j,0xff000000|colors[s][pass==0?1:v-'0']);
    }
    try(var zip=new ZipOutputStream(Files.newOutputStream(Path.of("outputs/RiftIcons-26.4.1.zip")))){
        zip.putNextEntry(new ZipEntry("pack.mcmeta"));
        zip.write("""
        {"pack":{"description":"RiftCore • Знаки привилегий","min_format":[104,0],"max_format":[104,0]}}
        """.getBytes(java.nio.charset.StandardCharsets.UTF_8));zip.closeEntry();
        zip.putNextEntry(new ZipEntry("assets/minecraft/font/default.json"));
        zip.write("""
        {"providers":[{"type":"bitmap","file":"rift:font/ranks.png","height":10,"ascent":8,"chars":["\ue201\ue202\ue203"]}]}
        """.getBytes(java.nio.charset.StandardCharsets.UTF_8));zip.closeEntry();
        zip.putNextEntry(new ZipEntry("assets/rift/textures/font/ranks.png"));ImageIO.write(image,"png",zip);zip.closeEntry();
    }
 }
}
