import com.tgam.receiver.Protocol;
public class ProtocolTest {
 static void check(boolean b){if(!b)throw new AssertionError();}
 static byte[] finish(byte[] b){int c=Protocol.crc(b,2,b.length-2);b[b.length-2]=(byte)(c>>8);b[b.length-1]=(byte)c;return b;}
 static void reject(byte[] b){try{Protocol.decode(b);throw new AssertionError("accepted invalid");}catch(IllegalArgumentException expected){}}
 public static void main(String[] args)throws Exception{
  byte[] raw=new byte[74];raw[0]=(byte)0xa5;raw[1]=0x5a;raw[2]=1;raw[3]=0x44;raw[7]=32;finish(raw);
  check((raw[72]&255)==0xcf&&(raw[73]&255)==0x0c);check(Protocol.decode(raw).sequence==32);
  raw[8]=(byte)0x80;raw[9]=0;raw[10]=0x7f;raw[11]=(byte)0xff;raw[12]=(byte)0xff;raw[13]=(byte)0xff;finish(raw);
  Protocol.Frame f=Protocol.decode(raw);check(f.raw[0]==-32768&&f.raw[1]==32767&&f.raw[2]==-1);
  byte[] m=new byte[38];m[0]=(byte)0xa5;m[1]=0x5a;m[2]=2;m[3]=32;m[4]=2;m[6]=(byte)0x83;m[7]=24;for(int i=0;i<8;i++)m[10+3*i]=(byte)(i+1);m[32]=4;m[33]=50;m[34]=5;m[35]=60;finish(m);
  check((m[36]&255)==0xf6&&(m[37]&255)==0x83);f=Protocol.decode(m);check(f.attention==50&&f.meditation==60&&f.quality==0&&f.powers[7]==8);
  byte[] shortMetric={(byte)0xa5,0x5a,2,6,5,60,2,0,4,50,0,0};f=Protocol.decode(finish(shortMetric));check(f.powers==null&&f.attention==50);
  for(int i=0;i<m.length;i++){byte[] corrupt=m.clone();corrupt[i]^=1;reject(corrupt);}
  for(int i=0;i<raw.length;i++)reject(java.util.Arrays.copyOf(raw,i));
  byte[] malformed={(byte)0xa5,0x5a,2,2,(byte)0x83,24,0,0};reject(finish(malformed));
  byte[] unknown={(byte)0xa5,0x5a,2,4,0x06,42,0x04,50,0,0};check(Protocol.decode(finish(unknown)).attention==50);
  if(args.length>0){byte[] stream=java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(args[0]));int pos=0,count=0;while(pos<stream.length){int n=(stream[pos+3]&255)+6;Protocol.decode(java.util.Arrays.copyOfRange(stream,pos,pos+n));pos+=n;count++;}check(count>0);System.out.println("C firmware -> Java interoperability: "+count+" frames PASS");}
  System.out.println("Java protocol tests PASS: document CRC vectors, signed RAW, TLV order, corruption, truncation");
 }
}
