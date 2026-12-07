package com.nexdrum.musicalworld;
public final class PlaylistChecks {
    private static void check(String name,boolean result){if(!result)throw new AssertionError(name);System.out.println("PASS: "+name);}
    public static void main(String[] args){
        check("playlist advances",PlaylistOrder.afterEnd(0,3,0)==1);
        check("repeat off stops at end",PlaylistOrder.afterEnd(2,3,0)==-1);
        check("repeat all wraps",PlaylistOrder.afterEnd(2,3,1)==0);
        check("repeat one loops selected song",PlaylistOrder.afterEnd(1,3,2)==1);
        check("manual next overrides repeat one",PlaylistOrder.manual(1,3,1,2)==2);
        check("previous wraps only in repeat all",PlaylistOrder.manual(0,3,-1,1)==2&&PlaylistOrder.manual(0,3,-1,0)==-1);
        check("empty playlist stops",PlaylistOrder.afterEnd(-1,0,1)==-1);
        check("single song repeat all",PlaylistOrder.afterEnd(0,1,1)==0);
    }
}
