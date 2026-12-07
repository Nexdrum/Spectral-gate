package com.nexdrum.musicalworld;

final class PlaylistOrder {
    static final int OFF=0,ALL=1,ONE=2;
    static int manual(int current,int size,int direction,int mode){
        if(size<=0||current<0||current>=size)return -1;
        int target=current+direction;
        if(target>=0&&target<size)return target;
        return mode==ALL?Math.floorMod(target,size):-1;
    }
    static int afterEnd(int current,int size,int mode){
        if(size<=0||current<0||current>=size)return -1;
        if(mode==ONE)return current;
        return manual(current,size,1,mode);
    }
}
