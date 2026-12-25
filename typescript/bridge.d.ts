interface NativeBridge {
 uid(): string
 email(): string
 authenticate(method:string,email:string,password:string):void
 sync(uid:string,profile:string):void
 favourites(initial:string):string
 setFavourites(ids:string):void
 signedIn():boolean
 signIn():void
 lock():void
 alerts():boolean
 configure(quality:number,alerts:boolean):void
 downloads():string
 cancelDownload():void
 deleteDownload(id:string):void
 catalogue(token:string,kind:string,payload:string):void
 chooseVideo(token:string):void
 preload(id:string,episode:number):void
 play(key:string,payload:string):void
 drainProgress():string
 close():void
}
interface Window {
 AnipekNative:NativeBridge
 AnipekUI:Record<string,(...args:any[])=>unknown>
 anipekVersion?:string
}
interface AnimeTitle {
 id:string
 name:string
 img?:string
 banner?:string
 sub?:number
 dub?:number
 [field:string]:any
}
