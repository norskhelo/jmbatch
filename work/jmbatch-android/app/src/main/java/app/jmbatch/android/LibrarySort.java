package app.jmbatch.android;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import java.io.File;
import java.util.*;

/** Folders, favorites, then comics. Only the selected field reverses. */
final class LibrarySort {
    static List<LibraryStore.Entry> sorted(Context c,List<LibraryStore.Entry> source,String mode)throws java.io.IOException {
        return sorted(c,source,mode,false);
    }
    static List<LibraryStore.Entry> sorted(Context c,List<LibraryStore.Entry> source,String mode,boolean reverseOrder)throws java.io.IOException {
        return sorted(c,source,mode,reverseOrder,source);
    }
    static List<LibraryStore.Entry> sorted(Context c,List<LibraryStore.Entry> source,String mode,boolean reverseOrder,
                                          List<LibraryStore.Entry> unfiltered)throws java.io.IOException {
        List<LibraryStore.Entry> result=new ArrayList<>(source);
        if(mode.equals("reading")) {
            List<String> books=new ArrayList<>();
            Map<LibraryStore.Entry,String[]> folders=new IdentityHashMap<>();
            for(LibraryStore.Entry e:source) {
                if(e.isCollection())folders.put(e,NameSort.key(e.title));
                else books.add(e.title);
            }
            List<String> members=null;
            if(!source.isEmpty()&&!source.get(0).collection.isEmpty()){
                members=books;
                if(unfiltered!=source){
                    members=new ArrayList<>();
                    for(LibraryStore.Entry e:unfiltered)if(!e.isCollection())members.add(e.title);
                }
            }
            Comparator<String> reading=ReadingOrder.comparator(books,members);
            Comparator<LibraryStore.Entry> within=(a,b)->a.isCollection()
                ?NameSort.compare(folders.get(a),folders.get(b)):reading.compare(a.title,b.title);
            result.sort(GROUP.thenComparing(reverseOrder?within.reversed():within));
            return result;
        }
        Map<String,Long> facts=new HashMap<>(),folders=new HashMap<>();
        if(!mode.equals("name")&&!mode.equals("number")) {
            for(LibraryStore.Entry e:source) {
                if(e.isCollection())folders.put(e.uri,0L);
                else facts.put(e.uri,fact(c,e,mode));
            }
            // Include all members, not just the four-cover preview.
            if(!folders.isEmpty())for(LibraryStore.Entry e:LibraryStore.get(c).list("",false)) {
                if(!folders.containsKey(e.collection))continue;
                long value=Math.max(0,facts.computeIfAbsent(e.uri,key->fact(c,e,mode)));
                long previous=folders.get(e.collection);
                folders.put(e.collection,mode.equals("time")?Math.max(previous,value):previous+value);
            }
            facts.putAll(folders);
        }
        Map<LibraryStore.Entry,String[]> names=new IdentityHashMap<>();
        boolean byName=mode.equals("name");
        for(LibraryStore.Entry e:source)names.put(e,NameSort.key(e.title,byName));
        Comparator<LibraryStore.Entry> title=(a,b)->NameSort.compare(names.get(a),names.get(b));
        Comparator<LibraryStore.Entry> within;
        if(byName){
            within=reverseOrder?title.reversed():title;
        }else if(mode.equals("number")){
            Map<LibraryStore.Entry,String> numbers=new IdentityHashMap<>();
            for(LibraryStore.Entry e:source)numbers.put(e,e.isCollection()?null:number(e.id));
            within=(a,b)->compareNumbers(numbers.get(a),numbers.get(b),reverseOrder);
            within=within.thenComparing(title);
        }else{
            Comparator<LibraryStore.Entry> byValue=Comparator.comparingLong(e->facts.getOrDefault(e.uri,0L));
            // ↑ shows the newest books or the highest page/chapter counts first.
            within=(reverseOrder?byValue:byValue.reversed()).thenComparing(title);
        }
        result.sort(GROUP.thenComparing(within));
        return result;
    }
    private static final Comparator<LibraryStore.Entry> GROUP =
        Comparator.comparingInt(e->e.isCollection()?0:e.favorite?1:2);
    private static String number(String value) {
        if(value==null||value.isEmpty())return null;
        for(int i=0;i<value.length();i++)if(value.charAt(i)<'0'||value.charAt(i)>'9')return null;
        int start=0;while(start<value.length()-1&&value.charAt(start)=='0')start++;
        return value.substring(start);
    }
    private static int compareNumbers(String a,String b,boolean descending) {
        if(a==null)return b==null?0:1;
        if(b==null)return -1;
        int length=Integer.compare(a.length(),b.length());
        int comparison=length!=0?length:a.compareTo(b);
        return descending?-comparison:comparison;
    }
    private static long fact(Context c,LibraryStore.Entry e,String mode) {
        try {
            if(mode.equals("chapters"))return e.chapterCount;
            if(mode.equals("pages"))return e.pageCount;
            File local=AlbumStorage.local(c,Uri.parse(e.uri));
            if(local!=null)return local.lastModified();
            try(Cursor cur=c.getContentResolver().query(Uri.parse(e.uri),new String[]{"last_modified"},null,null,null)) {
                if(cur!=null&&cur.moveToFirst()&&!cur.isNull(0))return cur.getLong(0);
            }
            return 0;
        }catch(Exception ignored){return -1;}
    }
}
