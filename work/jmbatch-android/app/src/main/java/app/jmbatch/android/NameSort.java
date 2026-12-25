package app.jmbatch.android;

import java.util.*;

/** Left-to-right pinyin and numeric keys, using the same offline table as Windows. */
final class NameSort {
    private static final Map<Integer,String> READINGS = new HashMap<>();
    static {
        for(String row:NamePinyinData.GROUPS) {
            int split=row.indexOf('\t');
            String reading=row.substring(0,split);
            for(int i=split+1;i<row.length();) {
                int cp=row.codePointAt(i);i+=Character.charCount(cp);
                READINGS.put(cp,reading);
            }
        }
    }
    static String[] key(String title) {
        return key(title,true);
    }
    static String[] key(String title,boolean numeric) {
        String lower=title.toLowerCase(Locale.ROOT);
        String[] result=new String[lower.codePointCount(0,lower.length())];
        int size=0;
        for(int i=0;i<lower.length();) {
            int cp=lower.codePointAt(i);
            if(numeric&&Character.isDigit(cp)) {
                StringBuilder digits=new StringBuilder();
                while(i<lower.length()) {
                    cp=lower.codePointAt(i);
                    int digit=Character.digit(cp,10);
                    if(digit<0)break;
                    if(digit!=0||digits.length()>0)digits.append((char)('0'+digit));
                    i+=Character.charCount(cp);
                }
                result[size++]=digits.length()==0?"0":digits.toString();
            }else{
                result[size++]=READINGS.getOrDefault(cp,new String(Character.toChars(cp)));
                i+=Character.charCount(cp);
            }
        }
        return size==result.length?result:Arrays.copyOf(result,size);
    }
    static int compare(String[] left,String[] right) {
        for(int i=0;i<Math.min(left.length,right.length);i++) {
            String a=left[i],b=right[i];
            // Compare significant digit counts first, without parsing bounded integers.
            if(Character.isDigit(a.charAt(0))&&Character.isDigit(b.charAt(0))&&a.length()!=b.length())
                return Integer.compare(a.length(),b.length());
            int result=compareCodePoints(a,b);
            if(result!=0)return result;
        }
        return Integer.compare(left.length,right.length);
    }
    private static int compareCodePoints(String left,String right) {
        int a=0,b=0;
        while(a<left.length()&&b<right.length()) {
            int x=left.codePointAt(a),y=right.codePointAt(b);
            if(x!=y)return Integer.compare(x,y);
            a+=Character.charCount(x);b+=Character.charCount(y);
        }
        return Integer.compare(left.length()-a,right.length()-b);
    }
    private NameSort() {}
}
