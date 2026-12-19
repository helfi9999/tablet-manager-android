package de.tabletmanager.client;

public final class WebDisplayPolicyTest {
    private static void require(boolean value,String label) {
        if(!value)throw new AssertionError(label);
    }
    public static void main(String[] args) {
        WebDisplayPolicy.Settings original=WebDisplayPolicy.defaults();
        require(!original.zoom&&!original.overview&&!original.wide&&!original.desktop&&!original.reset&&!original.lock,
            "old visual defaults preserved");
        require(original.initialScale==0&&original.textZoom==100,"default zoom and text");
        for(int v:new int[]{0,10,20,50,100,200,300})require(WebDisplayPolicy.validScale(v),"scale "+v);
        for(int v:new int[]{-1,1,9,301,Integer.MAX_VALUE})require(!WebDisplayPolicy.validScale(v),"bad scale "+v);
        for(int v:new int[]{50,100,200})require(WebDisplayPolicy.validText(v),"text "+v);
        require(!WebDisplayPolicy.validText(49)&&!WebDisplayPolicy.validText(201),"text bounds");
        WebDisplayPolicy.Settings scaled=new WebDisplayPolicy.Settings(true,true,true,20,100,true,false,false);
        require(WebDisplayPolicy.requiresReload(original,scaled),"layout needs reload");
        require(WebDisplayPolicy.initialScaleChanged(original,scaled),"scale applied before reload");
        require(!WebDisplayPolicy.requiresReload(scaled,scaled),"unchanged settings no reload");
        require(!WebDisplayPolicy.initialScaleChanged(scaled,scaled),"unchanged scale not reset");
        WebDisplayPolicy.Settings live=new WebDisplayPolicy.Settings(true,false,false,0,120,false,true,false);
        require(!WebDisplayPolicy.requiresReload(original,live),"zoom/text/reset changes live");
        require(!WebDisplayPolicy.initialScaleChanged(original,live),"preserve existing zoom on live changes");
        String mobile="Mozilla/5.0 (Linux; Android 7.1.1; SM-T555 Build/ABC; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/119.0.0.0 Mobile Safari/537.36";
        String desk=WebDisplayPolicy.userAgent(mobile,true);
        require(desk.contains("(X11; Linux x86_64)")&&!desk.contains("Android")&&!desk.contains(" Mobile "),"desktop platform");
        require(desk.contains("Chrome/119.0.0.0")&&desk.contains("AppleWebKit/537.36"),"real engine");
        require(WebDisplayPolicy.userAgent(mobile,false).equals(mobile),"restore default UA");
        boolean rejected=false;
        try {new WebDisplayPolicy.Settings(false,false,false,500,100,false,false,false);}catch(IllegalArgumentException ex){rejected=true;}
        require(rejected,"invalid settings rejected");
        WebDisplayPolicy.Settings fixed=new WebDisplayPolicy.Settings(true,true,true,20,100,true,false,true);
        require(WebDisplayPolicy.effectiveZoom(scaled),"unlocked pinch zoom");
        require(!WebDisplayPolicy.effectiveZoom(fixed)&&fixed.zoom,"lock disables pinch, retains preference");
        require(WebDisplayPolicy.scrollCoordinate(true,120)==0&&WebDisplayPolicy.scrollCoordinate(true,-10)==0,"locked main viewport");
        require(WebDisplayPolicy.scrollCoordinate(false,120)==120,"unlocked scroll");
        require(!WebDisplayPolicy.requiresReload(scaled,fixed),"toggle lock without reloading");
        String lockScript=WebDisplayPolicy.viewportLockScript(true);
        String unlockScript=WebDisplayPolicy.viewportLockScript(false);
        require(lockScript.contains("html,body{overflow:hidden!important")&&lockScript.contains("window.scrollTo(0,0)"),"outer document lock");
        require(!lockScript.contains("preventDefault")&&!lockScript.contains("touch-action"),"widget touch preserved");
        require(unlockScript.contains("removeChild(style)")&&unlockScript.contains("data-tm-lock"),"remove only our style");
        require(!unlockScript.contains("scrollTo"),"unlock does not jump");
        System.out.println("WebDisplayPolicyTest passed");
    }
}
