package app.jmbatch.android;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Build;
import android.os.ext.SdkExtensions;
import android.provider.MediaStore;

/** Shared image-only entry point. Fall back on launch failure, never on a user's cancellation. */
final class ImagePicker {
    private static final String IMAGES="image/*";
    // Photo picker contract for devices where the picker is supplied by an OEM system app.
    private static final String OEM_PICK="androidx.activity.result.contract.action.PICK_IMAGES";
    private static final String OEM_MAX="androidx.activity.result.contract.extra.PICK_IMAGES_MAX";

    static boolean open(Activity activity,int request,boolean multiple){
        if(openPlatform(activity,request,multiple))return true;

        Intent oem=new Intent(OEM_PICK);
        ComponentName picker=systemHandler(activity,oem);
        if(picker!=null){
            oem.setComponent(picker).setType(IMAGES);
            if(multiple)oem.putExtra(OEM_MAX,Integer.MAX_VALUE);
            if(launch(activity,request,oem))return true;
        }

        Intent gallery=new Intent(Intent.ACTION_PICK)
                .setDataAndType(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,IMAGES)
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE,multiple);
        ComponentName album=systemHandler(activity,gallery);
        if(album!=null)gallery.setComponent(album);
        if(launch(activity,request,gallery))return true;

        Intent files=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType(IMAGES).putExtra(Intent.EXTRA_ALLOW_MULTIPLE,multiple)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        return launch(activity,request,files);
    }

    private static boolean openPlatform(Activity activity,int request,boolean multiple){
        if(Build.VERSION.SDK_INT<30)return false;
        try{
            if(Build.VERSION.SDK_INT<33&&SdkExtensions.getExtensionVersion(Build.VERSION_CODES.R)<2)return false;
            Intent intent=new Intent(MediaStore.ACTION_PICK_IMAGES).setType(IMAGES);
            if(multiple){
                int limit=MediaStore.getPickImagesMaxLimit();
                if(limit<2)return false;
                intent.putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX,limit);
            }
            return launch(activity,request,intent);
        }catch(LinkageError | IllegalStateException | IllegalArgumentException | SecurityException unavailable){
            // Some Android 11/12 builds lack the modular photo picker APIs.
            return false;
        }
    }

    private static ComponentName systemHandler(Activity activity,Intent intent){
        int flags=PackageManager.MATCH_DEFAULT_ONLY|PackageManager.MATCH_SYSTEM_ONLY;
        try{
            for(ResolveInfo info:activity.getPackageManager().queryIntentActivities(intent,flags)){
                ActivityInfo target=info.activityInfo;
                if(target!=null&&target.enabled&&target.exported)
                    return new ComponentName(target.packageName,target.name);
            }
        }catch(SecurityException unavailable){ /* Still try the ordinary gallery action. */ }
        return null;
    }

    private static boolean launch(Activity activity,int request,Intent intent){
        try{
            activity.startActivityForResult(intent,request);
            return true;
        }catch(ActivityNotFoundException | SecurityException | IllegalArgumentException unavailable){
            return false;
        }
    }
}
