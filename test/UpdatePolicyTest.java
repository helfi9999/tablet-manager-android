package de.tabletmanager.client;

public final class UpdatePolicyTest {
    private static void require(boolean value,String label) {
        if(!value)throw new AssertionError(label);
    }
    private static String asset(String version) {return UpdatePolicy.downloadUrl(version);}
    private static String release(String tag,String filename,String url,String state,long size,boolean draft,boolean pre) {
        return UpdatePolicy.releaseVersion(tag,filename,url,state,size,draft,pre);
    }
    public static void main(String[] args) {
        require(UpdatePolicy.compare("0.2.10","0.2.9")>0,"numeric version");
        require(UpdatePolicy.compare("1.0.0","0.99.99")>0,"major version");
        require(UpdatePolicy.compare("0.2.3","0.2.3")==0,"same version");
        for(String bad:new String[]{"v0.2.3","0.02.3","1.2","1.2.3-beta","1.2.3/../../","1.2.2147483648",""}) {
            require(!UpdatePolicy.validVersion(bad),"reject "+bad);
        }
        require(UpdatePolicy.REPOSITORY.equals("helfi9999/tablet-manager-android"),"new repository");
        String v="0.2.3",tag="client-v"+v,name=UpdatePolicy.APK_NAME,url=asset(v);
        require(v.equals(release(tag,name,url,"uploaded",100,false,false)),"valid release");
        require(release("v"+v,name,url,"uploaded",100,false,false)==null,"adapter tag");
        require(release(tag,name,"https://other.invalid/app.apk","uploaded",100,false,false)==null,"other host");
        require(release(tag,name,url+"?x=1","uploaded",100,false,false)==null,"wrong URL");
        require(release(tag,"app-debug.apk",url,"uploaded",100,false,false)==null,"debug APK");
        require(release(tag,name,url,"new",100,false,false)==null,"not uploaded");
        require(release(tag,name,url,"uploaded",0,false,false)==null,"empty APK");
        require(release(tag,name,url,"uploaded",100,true,false)==null,"draft");
        require(release(tag,name,url,"uploaded",100,false,true)==null,"prerelease");
        require("0.2.10".equals(UpdatePolicy.newer("0.2.10","0.2.9")),"never downgrade selection");
        require("0.2.10".equals(UpdatePolicy.newer("0.2.9","0.2.10")),"highest selection");
        require(UpdatePolicy.newer(null,null)==null,"no eligible release");
        require(UpdatePolicy.due(true,true,false,-1,0),"first check");
        require(!UpdatePolicy.due(false,true,false,-1,0),"opt in");
        require(!UpdatePolicy.due(true,false,false,-1,0),"foreground only");
        require(!UpdatePolicy.due(true,true,true,-1,0),"no overlap");
        require(!UpdatePolicy.due(true,true,false,0,UpdatePolicy.DAILY_MS-1),"rate limit");
        require(UpdatePolicy.due(true,true,false,0,UpdatePolicy.DAILY_MS),"daily");
        System.out.println("UpdatePolicyTest passed");
    }
}
