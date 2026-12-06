package bms.player.beatoraja.ir;

import bms.player.beatoraja.IRConfig;
import bms.player.beatoraja.MainController.IRStatus;
import bms.player.beatoraja.song.SongReviewAccessor;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Real SQLite migration/cache and asynchronous request regressions; no real IR account. */
public final class IRFavoriteTest {
    private static final String HASH = "a".repeat(64);
    public static void main(String[] args) throws Exception {
        validationAndProtocol(); migration(); synchronization(); coalescing();
        System.out.println("IRFavoriteTest passed (flags, worker DTOs, local visibility migration, account cache, Primary sync, failures)");
    }
    private static void validationAndProtocol() {
        for (int flag : new int[]{1,2,4,8,16,32}) {
            var review = new IRReview(HASH.toUpperCase(Locale.ROOT), null, null, new IRFavoriteUpdate(flag, false), 2);
            var json = IsolatedIRConnection.createJson();
            var dto = IRWorkerProtocol.Review.from(review);
            var restored = json.fromJson(IRWorkerProtocol.Review.class, json.toJson(dto)).toIRReview();
            check(restored.equals(review), "Nested favorite and explicit false survive the worker protocol");
        }
        for (int flag : new int[]{-1,0,3,64,128,256}) rejects(() -> new IRFavoriteUpdate(flag,true));
        rejects(() -> new IRReview(HASH,null,null,new IRFavoriteUpdate(1,true),null));
        rejects(() -> new IRReview(HASH,12.0,null,new IRFavoriteUpdate(1,true),0));
        rejects(() -> new IRReview(HASH,null,"comment",new IRFavoriteUpdate(1,true),0));
        rejects(() -> new IRReviewState(HASH,3,0));
        rejects(() -> new IRReviewState(HASH,0,256));
        rejects(() -> new IRReviewState("bad",0,0));
        check(new TestIRConnectionBase(){}.getReview(HASH,0) == IRReviewState.UNSUPPORTED,"Old plugins return explicit unsupported lookup");
    }
    private static void migration() throws Exception {
        Path dir=Files.createTempDirectory("reaction-migration-"); Path file=dir.resolve("review.db");
        Class.forName("org.sqlite.JDBC");
        try (var connection=DriverManager.getConnection("jdbc:sqlite:"+file); var statement=connection.createStatement()) {
            statement.execute("CREATE TABLE review (sha256 TEXT PRIMARY KEY,tag TEXT,favorite INTEGER,levelreview REAL,comment TEXT)");
            statement.execute("INSERT INTO review VALUES ('"+HASH+"','tag',15,12.5,'comment')");
        }
        var accessor=new SongReviewAccessor(file.toString());
        var review=accessor.getSongReview(HASH);
        check(review.getHidden()==3 && review.getFavorite()==15,"Legacy bookmarks and both visibility flags survive");
        check(review.getLevelreview()==12.5 && review.getComment().equals("comment") && review.getTag().equals("tag"),"Other review fields survive migration");
        check(Files.exists(Path.of(file+".pre-reactions.bak")),"Backup precedes migration");
        try (var connection=DriverManager.getConnection("jdbc:sqlite:"+file); var statement=connection.createStatement();
                var rows=statement.executeQuery("SELECT favorite,hidden FROM review")) {
            check(rows.next() && rows.getInt(1)==3 && rows.getInt(2)==3,"Visibility is physically separate from bookmarks");
        }
        review.setFavorite(1); review.setHidden(2); accessor.setSongReview(review);
        var reopened=new SongReviewAccessor(file.toString()).getSongReview(HASH);
        check(reopened.getFavorite()==9 && reopened.getHidden()==2,"Migration runs once and preserves later changes");
        accessor.setIRReview("account-a",new IRReviewState(HASH,0,33));
        accessor.setIRReview("account-a",new IRReviewState(HASH,2,4));
        check(accessor.getIRReview("account-a",HASH,0).favorite()==33 && accessor.getIRReview("account-a",HASH,2).favorite()==4,"Cache separates LN modes");
        check(accessor.getIRReview("account-b",HASH,0)==null,"Cache cannot leak across accounts");
        check(accessor.getSongReview(HASH).getHidden()==2 && accessor.getSongReview(HASH).getLevelreview()==12.5,"IR state cannot overwrite local visibility or review level");
    }
    private static void synchronization() throws Exception {
        var primary=new IRConfig(); primary.setIrname("primary");
        var other=new IRConfig(); other.setIrname("secondary"); other.setSyncFavorite(true);
        var lookupCalls=new AtomicInteger(); var writes=new LinkedBlockingQueue<IRReview>();
        var state=new AtomicInteger(128); Thread caller=Thread.currentThread();
        var connection=new TestIRConnectionBase(){
            @Override public IRResponse<IRReviewState> getReview(String sha,int mode) {
                check(Thread.currentThread()!=caller,"Lookup stays off the game thread"); lookupCalls.incrementAndGet();
                return new SimpleIRResponse<>(true,"",new IRReviewState(sha,mode,state.get()));
            }
            @Override public IRResponse<Object> setReview(IRReview review) {
                check(Thread.currentThread()!=caller,"Update stays off the game thread"); writes.add(review);
                var update=review.favorite();
                state.set(update.selected()? state.get()|update.flag() : state.get()&~update.flag());
                return new SimpleIRResponse<>(true,"",new IRReviewState(review.sha256(),review.lnmode(),state.get()));
            }
        };
        var right=new IRStatus(primary,connection,new IRPlayerData("a","name",""));
        var wrong=new IRStatus(other,connection,new IRPlayerData("b","name",""));
        check(IRFavoriteSync.forPrimary(new IRConfig[]{primary,other},new IRStatus[]{right,wrong},null)==null,"Sync defaults off");
        primary.setSyncFavorite(true);
        check(IRFavoriteSync.forPrimary(new IRConfig[]{primary,other},new IRStatus[]{wrong},null)==null,"Never falls back to a secondary IR");
        try (var sync=new IRFavoriteSync(connection,null,"account",0)) {
            check(!sync.update(HASH,0,new IRFavoriteUpdate(1,true)).get(5,TimeUnit.SECONDS).isSucceeded(),"Cannot update before confirming a played score");
            check(sync.query(HASH,0,false).get(5,TimeUnit.SECONDS).getData().favorite()==128,"Query preserves reserved bits");
            sync.query(HASH,0,false).get(5,TimeUnit.SECONDS);
            check(lookupCalls.get()==1,"Repeated lookup uses the bounded-age cache");
            for (int flag:new int[]{1,2,4,8,16,32}) check(sync.update(HASH,0,new IRFavoriteUpdate(flag,true)).get(5,TimeUnit.SECONDS).isSucceeded(),"Each individual reaction can be selected");
            check(state.get()==191 && writes.size()==6,"All flags survive independent requests");
            sync.update(HASH,0,new IRFavoriteUpdate(1,false)).get(5,TimeUnit.SECONDS);
            check(state.get()==190,"Removing one reaction preserves every other and reserved bit");
            state.set(16); sync.query(HASH,0,true).get(5,TimeUnit.SECONDS);
            check(lookupCalls.get()==2,"Force refresh picks up web changes");
        }
        var failedWrites=new AtomicInteger();
        var failure=new TestIRConnectionBase(){
            @Override public IRResponse<IRReviewState> getReview(String sha,int mode) {return new SimpleIRResponse<>(true,"",new IRReviewState(sha,mode,0));}
            @Override public IRResponse<Object> setReview(IRReview update) {failedWrites.incrementAndGet();return IRSubmissionResponse.unknown("timeout");}
        };
        try (var sync=new IRFavoriteSync(failure,null,"account",0)) {
            sync.query(HASH,0,true).get(5,TimeUnit.SECONDS);
            check(!sync.update(HASH,0,new IRFavoriteUpdate(1,true)).get(5,TimeUnit.SECONDS).isSucceeded(),"Uncertain write is not success");
            check(!sync.update(HASH,0,new IRFavoriteUpdate(2,true)).get(5,TimeUnit.SECONDS).isSucceeded() && failedWrites.get()==1,"Must refresh after failure; no automatic replay");
        }
    }
    private static void coalescing() throws Exception {
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var writes = new LinkedBlockingQueue<IRReview>();
        var state = new AtomicInteger();
        var connection = new TestIRConnectionBase() {
            @Override public IRResponse<IRReviewState> getReview(String sha, int mode) {
                return new SimpleIRResponse<>(true, "", new IRReviewState(sha, mode, state.get()));
            }
            @Override public IRResponse<Object> setReview(IRReview review) {
                writes.add(review);
                if (writes.size() == 1) {
                    entered.countDown();
                    try { check(release.await(5, TimeUnit.SECONDS), "Release blocked update"); }
                    catch (InterruptedException error) { Thread.currentThread().interrupt(); }
                }
                var update = review.favorite();
                state.set(update.selected() ? state.get() | update.flag() : state.get() & ~update.flag());
                return new SimpleIRResponse<>(true, "", new IRReviewState(review.sha256(), review.lnmode(), state.get()));
            }
        };
        try (var sync = new IRFavoriteSync(connection, null, "account", 0)) {
            sync.query(HASH, 0, true).get(5, TimeUnit.SECONDS);
            var first = sync.update(HASH, 0, new IRFavoriteUpdate(1, true));
            check(entered.await(5, TimeUnit.SECONDS), "First update starts asynchronously");
            var second = sync.update(HASH, 0, new IRFavoriteUpdate(2, true));
            var third = sync.update(HASH, 0, new IRFavoriteUpdate(2, false));
            var fourth = sync.update(HASH, 0, new IRFavoriteUpdate(4, true));
            release.countDown();
            for (var future : List.of(first, second, third, fourth)) check(future.get(5, TimeUnit.SECONDS).isSucceeded(), "Coalesced callers all complete");
            check(writes.size() == 3 && state.get() == 5, "Keep the latest pending state per flag, and retain other flags");
        } finally { release.countDown(); }
    }

    private static void rejects(Runnable action){try{action.run();throw new AssertionError("Expected invalid review rejection");}catch(IllegalArgumentException expected){}}
    private static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
}
