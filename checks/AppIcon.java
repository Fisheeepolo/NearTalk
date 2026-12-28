import java.awt.*;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/** Rasterize the shared brand geometry for Xcode's universal app icon. */
class AppIcon {
    public static void main(String[] args) throws Exception {
        BufferedImage icon = new BufferedImage(1024,1024,BufferedImage.TYPE_INT_RGB);
        Graphics2D g=icon.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        Color base=new Color(0x07574E);
        g.setColor(base);g.fillRect(0,0,1024,1024);
        g.translate(512,490);g.scale(12.7,12.7);g.translate(-54,-54);
        Path2D.Float a=new Path2D.Float();
        a.moveTo(27,44);a.quadTo(27,30,41,30);a.lineTo(54,30);a.quadTo(68,30,68,44);
        a.lineTo(68,47);a.quadTo(68,61,54,61);a.lineTo(44,61);a.lineTo(32,71);a.lineTo(32,59);
        a.quadTo(27,55,27,47);a.closePath();
        g.setColor(new Color(0xB7FA91));g.fill(a);
        Path2D.Float b=new Path2D.Float();
        b.moveTo(42,58);b.quadTo(42,44,56,44);b.lineTo(67,44);b.quadTo(81,44,81,58);
        b.lineTo(81,61);b.quadTo(81,69,74,73);b.lineTo(74,83);b.lineTo(62,75);
        b.lineTo(56,75);b.quadTo(42,75,42,61);b.closePath();
        g.setColor(new Color(0xF8FFF7));g.fill(b);g.setColor(base);
        g.setStroke(new BasicStroke(4,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));g.draw(b);
        g.fillOval(51,57,6,6);g.fillOval(64,57,6,6);g.dispose();
        ImageIO.write(icon,"png",new File(args[0]));
    }
}
