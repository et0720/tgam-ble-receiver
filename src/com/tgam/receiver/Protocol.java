package com.tgam.receiver;

import java.util.ArrayList;
import java.util.List;

/** One complete protocol frame per BLE notification. No Android dependency. */
public final class Protocol {
 public static final class Frame {
  public int type;
  public long sequence;
  public short[] raw;
  public Integer quality, attention, meditation;
  public int[] powers;
 }
 public static int crc(byte[] b, int start, int end) {
  int c=0xffff;
  for(int i=start;i<end;i++) { c^=(b[i]&255)<<8; for(int j=0;j<8;j++) c=((c&0x8000)!=0 ? (c<<1)^0x1021 : c<<1)&0xffff; }
  return c;
 }
 public static Frame decode(byte[] b) {
  if(b==null || b.length<6 || (b[0]&255)!=0xa5 || (b[1]&255)!=0x5a) throw new IllegalArgumentException("帧头错误");
  int n=b[3]&255;
  if(b.length!=n+6) throw new IllegalArgumentException("帧长度错误");
  if(crc(b,2,b.length-2)!=(((b[b.length-2]&255)<<8)|(b[b.length-1]&255))) throw new IllegalArgumentException("CRC 错误");
  Frame f=new Frame(); f.type=b[2]&255;
  if(f.type==1) {
   if(n!=68) throw new IllegalArgumentException("波形长度错误");
   for(int i=4;i<8;i++) f.sequence=(f.sequence<<8)|(b[i]&255);
   f.raw=new short[32]; for(int i=0;i<32;i++) f.raw[i]=(short)(((b[8+2*i]&255)<<8)|(b[9+2*i]&255));
  } else if(f.type==2) {
   int end=4+n;
   for(int i=4;i<end;) {
    int ex=0; while(i<end && (b[i]&255)==0x55) {ex++;i++;}
    if(i>=end) throw new IllegalArgumentException("指标代码不完整");
    int code=b[i++]&255, len=1;
    if(code>=128) {if(i>=end) throw new IllegalArgumentException("指标长度缺失");len=b[i++]&255;}
    if(i+len>end) throw new IllegalArgumentException("指标被截断");
    if(ex==0) {
     if(code==2) f.quality=b[i]&255;
     else if(code==4) f.attention=b[i]&255;
     else if(code==5) f.meditation=b[i]&255;
     else if(code==0x83) {
      if(len!=24) throw new IllegalArgumentException("频段长度错误");
      f.powers=new int[8];for(int k=0;k<8;k++) f.powers[k]=((b[i+k*3]&255)<<16)|((b[i+k*3+1]&255)<<8)|(b[i+k*3+2]&255);
     }
    }
    i+=len;
   }
  } else throw new IllegalArgumentException("未知帧类型");
  return f;
 }
}
