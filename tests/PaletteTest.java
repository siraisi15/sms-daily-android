package org.fossify.messages.daily;
import java.util.Random;
public class PaletteTest {
    public static void main(String[] args) {
        Random random=new Random(24);
        for(boolean night:new boolean[]{false,true}){
            for(int i=0;i<2500;i++){
                int[] input=new int[4];
                if(i>=15)for(int j=0;j<4;j++)input[j]=random.nextInt()|0xff000000;
                Palette p=new Palette(night,Palette.SEEDS[i%15],input);
                for(int j=0;j<4;j++){
                    int bg=p.block(j);
                    assert i<15 || bg==input[j];
                    for(int fg:new int[]{Palette.text(bg),Palette.muted(bg),p.tint(bg),p.amber(bg)})
                        assert Palette.contrast(bg,fg)>=4.5;
                }
            }
        }
        System.out.println("Palette tests passed");
    }
}
