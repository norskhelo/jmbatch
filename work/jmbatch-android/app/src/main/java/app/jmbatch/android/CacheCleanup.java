package app.jmbatch.android;

import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Set;
import java.util.regex.Pattern;

/** Only known task artifacts. Callers must keep workers out until cleanup finishes. */
public final class CacheCleanup {
    private static final Pattern TASK_KEY=Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    public interface Progress { void update(Result result); }
    public static final class Result {
        public long files, bytes;
        public int errors;
        public void add(Result other){files+=other.files;bytes+=other.bytes;errors+=other.errors;}
        public String message(boolean automatic){
            return message(automatic,DownloadDisplay.size(bytes));
        }
        String message(boolean automatic,String size){
            return (automatic?"自动清理":"缓存清理")+"：已删除 "+files+" 个文件，释放 "+size
                +(errors>0?"；"+errors+" 项未能清理，可稍后重试":"");
        }
    }
    private static void safe(File file,File owner)throws IOException{
        Path root=owner.getAbsoluteFile().toPath().normalize(),path=file.getAbsoluteFile().toPath().normalize();
        if(!path.startsWith(root))throw new IOException("缓存路径越界");
        for(Path p=path;p!=null&&p.startsWith(root);p=p.getParent()){
            if(!Files.exists(p,LinkOption.NOFOLLOW_LINKS))continue;
            BasicFileAttributes attributes=Files.readAttributes(p,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
            Path expected=p.getParent().toRealPath().resolve(p.getFileName());
            if(attributes.isSymbolicLink()||attributes.isOther()||!p.toRealPath().equals(expected))throw new IOException("拒绝清理链接路径");
        }
        if(!file.getCanonicalPath().startsWith(owner.getCanonicalPath()+File.separator))throw new IOException("缓存路径越界");
    }
    private static void remove(File file,File owner,Result result,Progress progress){
        try{
            safe(file,owner);
            if(!file.exists())return;
            if(file.isDirectory()){
                File[] children=file.listFiles();if(children==null)throw new IOException("无法读取缓存目录");
                for(File child:children)remove(child,owner,result,progress);
                if(!file.delete())throw new IOException("无法清理缓存目录");
            }else if(file.isFile()){
                long bytes=file.length();if(!file.delete())throw new IOException("无法清理缓存文件");
                result.files++;result.bytes+=bytes;if(result.files%100==0)progress.update(result);
            }
        }catch(IOException|SecurityException error){result.errors++;}
    }
    private static void partials(File file,File owner,Result result,Progress progress){
        try{
            safe(file,owner);
            if(file.isDirectory()){
                File[] children=file.listFiles();if(children==null)throw new IOException("无法读取缓存目录");
                for(File child:children)partials(child,owner,result,progress);
            }else if(file.getName().endsWith(".jpg.download")||file.getName().endsWith(".jpg.partial"))remove(file,owner,result,progress);
        }catch(IOException|SecurityException error){result.errors++;}
    }
    public static Result clean(File cache,File owner,boolean completed,boolean keepImages,Progress progress){
        Result result=new Result();
        cleanTask(cache,owner,completed,keepImages,false,result,progress);
        progress.update(result);return result;
    }

    /** Only for whole-queue cleanup while the caller holds the global file reservation. */
    public static Result cleanOrphans(File owner,Set<String> queued,Progress progress){
        Result result=new Result();
        try{
            if(Files.notExists(owner.toPath(),LinkOption.NOFOLLOW_LINKS))return result;
            safe(owner,owner.getAbsoluteFile().getParentFile());
            File[] entries=owner.listFiles();
            if(entries==null)throw new IOException("无法读取下载缓存目录");
            for(File cache:entries){
                String key=cache.getName();
                if(!TASK_KEY.matcher(key).matches()||queued.contains(key))continue;
                // Do not use discard here. Unknown files in a former task must survive.
                cleanTask(cache,owner,true,false,true,result,progress);
            }
        }catch(IOException|SecurityException error){result.errors++;}
        progress.update(result);return result;
    }

    private static void cleanTask(File cache,File owner,boolean completed,boolean keepImages,
                                  boolean orphan,Result result,Progress progress){
        try{
            safe(cache,owner);
            if(!cache.exists())return;
            File[] children=cache.listFiles();if(children==null)throw new IOException("无法读取缓存目录");
            for(File file:children){
                String name=file.getName();
                if(name.equals("images")){
                    if(completed&&!keepImages)remove(file,owner,result,progress);else partials(file,owner,result,progress);
                }else if(name.equals("album-stage")||(completed&&name.equals("chapters"))){
                    remove(file,owner,result,progress);
                }else if(name.equals("export.partial.pdf")||name.equals("export.partial.zip")
                        ||name.equals("completed.json.tmp")||(orphan&&name.equals("completed.json"))){
                    if(Files.isDirectory(file.toPath(),LinkOption.NOFOLLOW_LINKS))continue;
                    remove(file,owner,result,progress);
                }
            }
            if(orphan){
                // Never recurse into other entries. A non-empty directory can contain unknown data.
                try{Files.deleteIfExists(cache.toPath());}catch(DirectoryNotEmptyException keepUnknown){}
            }
        }catch(IOException|SecurityException error){result.errors++;}
    }
    public static Result discard(File cache,File owner,Progress progress){
        Result result=new Result();
        if(!Files.exists(cache.toPath(),LinkOption.NOFOLLOW_LINKS))return result;
        remove(cache,owner,result,progress);
        progress.update(result);return result;
    }
    private CacheCleanup(){}
}
