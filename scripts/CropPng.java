import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/** Crops a PNG to rows [top, bottom) and optionally columns [left, right):
 *  java scripts/CropPng.java in.png out.png top bottom [left right] */
public class CropPng {
    public static void main(String[] args) throws Exception {
        if (args.length != 4 && args.length != 6) {
            System.err.println("usage: CropPng in.png out.png top bottom [left right]");
            System.exit(2);
        }
        BufferedImage in = ImageIO.read(new File(args[0]));
        int top = Math.max(0, Integer.parseInt(args[2]));
        int bottom = Math.min(in.getHeight(), Integer.parseInt(args[3]));
        int left = args.length == 6 ? Math.max(0, Integer.parseInt(args[4])) : 0;
        int right = args.length == 6 ? Math.min(in.getWidth(), Integer.parseInt(args[5])) : in.getWidth();
        if (bottom <= top || right <= left) throw new IllegalArgumentException("empty crop");
        ImageIO.write(in.getSubimage(left, top, right - left, bottom - top), "png", new File(args[1]));
    }
}
