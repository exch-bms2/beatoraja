package bms.player.beatoraja.select;

import static bms.player.beatoraja.SystemSoundManager.SoundType.FOLDER_CLOSE;

import java.io.BufferedInputStream;
import java.lang.reflect.Method;
import java.nio.file.*;
import java.util.*;
import java.util.logging.Logger;
import java.util.stream.Stream;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.Json;
import com.badlogic.gdx.utils.ObjectMap;
import com.badlogic.gdx.utils.Queue;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import bms.player.beatoraja.*;
import bms.player.beatoraja.CourseData.CourseDataConstraint;
import bms.player.beatoraja.CourseData.TrophyData;
import bms.player.beatoraja.table.BMSSearchAccessor;
import bms.player.beatoraja.ir.IRChartData;
import bms.player.beatoraja.ir.IRCourseData;
import bms.player.beatoraja.ir.IRTableData;
import bms.player.beatoraja.select.bar.*;
import bms.player.beatoraja.select.bar.ExecutableBar.RandomFolder;
import bms.player.beatoraja.property.EventDefinitions.EventType;
import bms.player.beatoraja.play.SecondaryScoringRule;
import bms.player.beatoraja.score.ScoreDataCache;
import bms.player.beatoraja.song.IllegalSongs;
import bms.player.beatoraja.song.SongData;
import bms.player.beatoraja.song.SongInformationAccessor;
import bms.player.beatoraja.table.CourseDataAccessor;
import bms.player.beatoraja.table.LocalTableFile;
import bms.player.beatoraja.table.TableDataAccessor;

/**
 * 楽曲バー管理用クラス
 *
 * @author exch
 */
public final class BarManager {
	
	private final MusicSelector select;
	/**
	 * 難易度表バー一覧
	 */
	private TableBar[] tables = new TableBar[0];
	private TableBar localTable;
	private DirectoryBar openLocalTable;
	private final IRTableLoader irTables = new IRTableLoader();
	/** Bars made from the tables of each IR, by the position of the IR. */
	private final SortedMap<Integer, List<IRTableBar>> irTableBars = new TreeMap<>();
	private boolean disposed;
	private boolean suspended;

	private Bar[] commands;
	
	private TableBar courses;

	private HashBar[] favorites = new HashBar[0];

	/**
	 * 現在のフォルダ階層
	 */
	private final Queue<DirectoryBar> dir = new Queue<>();
	private String dirString = "";
	/**
	 * 現在表示中のバー一覧
	 */
	Bar[] currentsongs;
	/**
	 * 選択中のバーのインデックス
	 */
	int selectedindex;

	/**
	 * 各階層のフォルダを開く元となったバー
	 */
	private final Queue<Bar> sourcebars = new Queue<>();

	// jsonで定義したrandom bar (folder)
	private List<RandomFolder> randomFolderList;

	// システム側で挿入されるルートフォルダ
	private final ObjectMap<String, Bar> appendFolders = new ObjectMap<String, Bar>();
	/**
	 * 検索結果バー一覧
	 */
	private final Array<SearchWordBar> search = new Array<SearchWordBar>();
	/**
	 * ランダムコース結果バー一覧
	 */
	private final Array<RandomCourseResult> randomCourseResult = new Array<>();

	BarContentsLoaderThread loader;

	public BarManager(MusicSelector select) {
		this.select = select;
	}
	
	void init() {
		TableDataAccessor tdaccessor = new TableDataAccessor(select.resource.getConfig().getTablepath());

		TableData[] unsortedtables = tdaccessor.readAllExcept(LocalTableFile.FILE_NAME);
		final List<TableData> sortedtables = new ArrayList<TableData>(unsortedtables.length);
		
		for(String url : select.resource.getConfig().getTableURL()) {
			for(int i = 0;i < unsortedtables.length;i++) {
				final TableData td = unsortedtables[i];
				if(td != null && url.equals(td.getUrl())) {
					sortedtables.add(td);
					unsortedtables[i] = null;
					break;
				}
			}
		}

		Arrays.stream(unsortedtables).filter(Objects::nonNull).forEach(td -> sortedtables.add(td));

		BMSSearchAccessor bmssearcha = new BMSSearchAccessor(select.resource.getConfig().getTablepath());

		Array<TableBar> table = new Array<TableBar>();

		sortedtables.stream().map(td -> {
			if (td.getName().equals("BMS Search")) {
				return new TableBar(select, td, bmssearcha);
			} else {
				return new TableBar(select, td,
						new TableDataAccessor.DifficultyTableAccessor(select.resource.getConfig().getTablepath(), td.getUrl()));
			}			
		}).forEach(table::add);;

		new Thread(() -> {
			TableData td = bmssearcha.read();
			if (td != null) {
				tdaccessor.write(td);
			}
		}).start();

		var local = tdaccessor.read(LocalTableFile.FILE_NAME);
		if (local != null) {
			localTable = createLocalTable(local);
			table.add(localTable);
		}
		this.tables = table.toArray(TableBar.class);


		TableDataAccessor.TableAccessor courseReader = new TableDataAccessor.TableAccessor("course") {
			@Override
			public TableData read() {
				TableData td = new TableData();
				td.setName("COURSE");
				td.setCourse(new CourseDataAccessor("course").readAll());
				return td;
			}

			@Override
			public void write(TableData td) {
			}
		};
		courses = new TableBar(select, courseReader.read(), courseReader);

		CourseData[] cds = new CourseDataAccessor("favorite").readAll();
//		if(cds.length == 0) {
//			cds = new CourseData[1];
//			cds[0] = new CourseData();
//			cds[0].setName("FAVORITE");
//		}
		
		favorites = Stream.of(cds).map(cd -> new HashBar(select, cd.getName(), cd.getSong())).toArray(HashBar[]::new);

		Array<Bar> l = new Array<Bar>();

		Array<Bar> lampupdate = new Array<Bar>();
		Array<Bar> scoreupdate = new Array<Bar>();
		for(int i = 0;i < 30;i++) {
			String s = i == 0 ? "TODAY" : i + "DAYS AGO";
			long t = ((System.currentTimeMillis() / 86400000) - i) * 86400;
			lampupdate.add(new CommandBar(select,  s, "scorelog.clear > scorelog.oldclear AND scorelog.date >= "  + t + " AND scorelog.date < " + (t + 86400)));
			scoreupdate.add(new CommandBar(select,  s,  "scorelog.score > scorelog.oldscore AND scorelog.date >= "  + t + " AND scorelog.date < " + (t + 86400)));
		}
		l.add(new ContainerBar("LAMP UPDATE", lampupdate.toArray(Bar.class)));
		l.add(new ContainerBar("SCORE UPDATE", scoreupdate.toArray(Bar.class)));
		try {
			Json json = new Json();
			CommandFolder[] cf = json.fromJson(CommandFolder[].class,
					new BufferedInputStream(Files.newInputStream(Paths.get("folder/default.json"))));
			Stream.of(cf).forEach(folder -> l.add(createCommandBar(select, folder)));
		} catch (Throwable e) {
			e.printStackTrace();
		}
		
		try {
			ObjectMapper objectMapper = new ObjectMapper();
			randomFolderList = objectMapper.readValue(
					new BufferedInputStream(Files.newInputStream(Paths.get("random/default.json"))),
					new TypeReference<List<RandomFolder>>() {
					});
		} catch (Throwable e) {
			randomFolderList = new ArrayList<RandomFolder>();
			RandomFolder randomFolder = new RandomFolder();
			randomFolder.setName("RANDOM SELECT");
			randomFolderList.add(randomFolder);
			e.printStackTrace();
		}

		commands = l.toArray(Bar.class);
		irTables.start(select.main.getIRStatus());
	}

	private TableBar createLocalTable(TableData data) {
		return new TableBar(select, data, new TableDataAccessor.DifficultyTableAccessor(
				select.resource.getConfig().getTablepath(), data.getUrl()));
	}

	/** Reloads only the editable local table, leaving IR and downloaded tables untouched. */
	private boolean reloadLocalTable() {
		var previous = tables;
		try {
			var accessor = new TableDataAccessor(select.resource.getConfig().getTablepath());
			var data = accessor.read(LocalTableFile.FILE_NAME);
			if (data == null) return false;
			var replacement = createLocalTable(data);
			int index = Arrays.asList(previous).indexOf(localTable);
			var updated = Arrays.copyOf(previous, index < 0 ? previous.length + 1 : previous.length);
			updated[index < 0 ? previous.length : index] = replacement;
			tables = updated;
			if (dir.size == 0 && !updateBar()) {
				tables = previous;
				return false;
			}
			localTable = replacement;
			return true;
		} catch (RuntimeException e) {
			tables = previous;
			Logger.getGlobal().warning("Local table reload failed: " + e.getClass().getSimpleName());
			return false;
		}
	}

	public boolean handleLocalTableUpdate(Bar selected) {
		boolean browsingLocal = dir.size > 0 && (dir.first() == localTable || dir.first() == openLocalTable);
		boolean firstLoad = localTable == null && dir.size == 0 && selected == courses
				&& Files.isRegularFile(Paths.get(select.resource.getConfig().getTablepath(), LocalTableFile.FILE_NAME));
		if (!browsingLocal && !firstLoad && (localTable == null || selected != localTable)) return false;
		var currentRoot = browsingLocal ? dir.first() : null;
		boolean reloaded = reloadLocalTable();
		if (reloaded) openLocalTable = currentRoot;
		select.main.getMessageRenderer().addMessage(
				reloaded ? (browsingLocal ? "Local table reloaded. Return to the root and reopen it." : "Local table reloaded")
						: "Local table reload failed. Previous table kept.",
				3000, reloaded ? com.badlogic.gdx.graphics.Color.GREEN : com.badlogic.gdx.graphics.Color.RED, 1);
		return true;
	}

	/** Applies completed metadata on the selection/render thread only. */
	void updateIRTables() {
		if (disposed) return;
		var arrived = irTables.take();
		if (arrived.isEmpty()) return;
		var others = new ArrayList<>(Arrays.asList(tables));
		irTableBars.values().forEach(bars -> bars.forEach(table -> others.remove(table.bar)));
		for (var received : arrived) {
			var bars = new ArrayList<IRTableBar>();
			for (IRTableData entry : received.tables()) {
				try {
					TableData data = toTableData(entry);
					if (data.validate()) bars.add(new IRTableBar(received.irname(), data.getName(), data, new TableBar(select, data,
							new TableDataAccessor.DifficultyTableAccessor(select.resource.getConfig().getTablepath(), data.getUrl()))));
				} catch (RuntimeException e) {
					Logger.getGlobal().warning("IRテーブルを無視します : " + e.getClass().getSimpleName());
				}
			}
			irTableBars.put(received.index(), bars);
		}
		nameIRTables(others);

		// The order of the IRs decides, not which of them answered first.
		List<TableBar> combined = new ArrayList<>(others);
		irTableBars.values().forEach(bars -> bars.forEach(table -> combined.add(table.bar)));
		if (combined.size() == tables.length) return;
		tables = combined.toArray(TableBar[]::new);
		// Do not navigate out of a folder or rebuild its contents when metadata arrives.
		if (dir.size == 0) updateBar();
	}

	/** Tells tables of the same name apart by their IR. */
	private void nameIRTables(List<TableBar> others) {
		var sources = new HashMap<String, Set<String>>();
		others.forEach(bar -> sources.computeIfAbsent(bar.getTitle(), name -> new HashSet<>()).add(""));
		irTableBars.values().forEach(bars -> bars.forEach(
				table -> sources.computeIfAbsent(table.name, name -> new HashSet<>()).add(table.irname)));
		irTableBars.values().forEach(bars -> bars.forEach(table -> table.data.setName(
				sources.get(table.name).size() > 1 ? table.name + " (" + table.irname + ")" : table.name)));
	}

	private record IRTableBar(String irname, String name, TableData data, TableBar bar) {
	}

	public void dispose() { disposed = true; stopLoader(); irTables.close(); }

	void suspendLoading() {
		suspended = true;
		stopLoader();
	}

	void resumeLoading() {
		suspended = false;
	}

	private void stopLoader() {
		if (loader != null) {
			loader.stopRunning();
			loader = null;
		}
	}

	static TableData toTableData(IRTableData entry) {
		Objects.requireNonNull(entry);
		TableData data = new TableData(); data.setName(entry.name);
		data.setFolder(Arrays.stream(entry.folders != null ? entry.folders : new IRTableData.IRTableFolder[0])
				.filter(Objects::nonNull).map(folder -> {
					TableData.TableFolder result = new TableData.TableFolder(); result.setName(folder.name);
					result.setSong(Arrays.stream(folder.charts != null ? folder.charts : new IRChartData[0])
							.filter(Objects::nonNull).map(BarManager::toSongData).toArray(SongData[]::new));
					return result;
				}).toArray(TableData.TableFolder[]::new));
		data.setCourse(Arrays.stream(entry.courses != null ? entry.courses : new IRCourseData[0])
				.filter(Objects::nonNull).map(course -> {
					CourseData result = new CourseData(); result.setName(course.name);
					result.setSong(Arrays.stream(course.charts).filter(Objects::nonNull).map(BarManager::toSongData).toArray(SongData[]::new));
					result.setConstraint(course.constraint);
					result.setTrophy(Arrays.stream(course.trophy).filter(Objects::nonNull).map(trophy -> {
						TrophyData item = new TrophyData(); item.setName(trophy.name);
						item.setMissrate(trophy.smissrate); item.setScorerate(trophy.scorerate); return item;
					}).toArray(TrophyData[]::new));
					result.setRelease(true); return result;
				}).toArray(CourseData[]::new));
		return data;
	}

	private static SongData toSongData(IRChartData chart) {
		SongData song = new SongData(); song.setSha256(chart.sha256); song.setMd5(chart.md5);
		song.setTitle(chart.title); song.setArtist(chart.artist); song.setGenre(chart.genre);
		song.setUrl(chart.url); song.setAppendurl(chart.appendurl);
		if (chart.mode != null) song.setMode(chart.mode.id);
		return song;
	}
	
	public boolean updateBar() {
		if (dir.size > 0) {
			return updateBar(dir.last());
		}
		return updateBar(null);
	}

	public boolean updateBar(DirectoryBar bar) {
		stopLoader();
		Bar prevbar = currentsongs != null ? currentsongs[selectedindex] : null;
		int prevdirsize = dir.size;
		Bar sourcebar = null;
		Array<Bar> l = new Array<Bar>();
		boolean showInvisibleCharts = false;
		boolean isSortable = true;

		// 起動後に削除・非表示にされて 1 曲も出せないときは、通常の一覧を出す。 / Shows the normal list when none of them can be shown any more.
		final SongData[] illegalSongs = IllegalSongs.count() > 0
				? Stream.of(select.getSongDatabase().getSongDatas(IllegalSongs.getAll()))
						.filter(song -> song != null && song.getPath() != null && (song.getSongReview().getFavorite()
								& (SongData.INVISIBLE_SONG | SongData.INVISIBLE_CHART)) == 0).toArray(SongData[]::new)
				: new SongData[0];

		if (illegalSongs.length > 0) {
			l.addAll(SongBar.toSongBarArray(illegalSongs));
		} else if (bar == null) {
			// root bar
			if (dir.size > 0) {
				prevbar = dir.first();
			}
			dir.clear();
			sourcebars.clear();
			l.addAll(new FolderBar(select, null, "e2977170").getChildren());
			l.add(courses);
			l.addAll(favorites);
			appendFolders.entries().forEach(e -> l.add(e.value));
			l.addAll(tables);
			l.addAll(commands);
			l.addAll(search);
		} else {
			showInvisibleCharts = bar.isShowInvisibleChart();
			if(dir.indexOf(bar, true) != -1) {
				while(dir.last() != bar) {
					prevbar = dir.removeLast();
					sourcebar = sourcebars.removeLast();
				}
				dir.removeLast();
			}
			l.addAll(bar.getChildren());
			isSortable = bar.isSortable();

			if (bar instanceof ContainerBar && randomCourseResult.size > 0) {
				StringBuilder str = new StringBuilder();
				for (Bar b : dir) {
					str.append(b.getTitle()).append(" > ");
				}
				str.append(bar.getTitle()).append(" > ");
				final String ds = str.toString();
				for (RandomCourseResult r : randomCourseResult) {
					if (r.dirString.equals(ds)) {
						l.add(r.course);
					}
				}
			}
		}

		if(!select.resource.getConfig().isShowNoSongExistingBar()) {
			Array<Bar> remove = new Array<Bar>();
			for (Bar b : l) {
				if ((b instanceof SongBar sb && !sb.existsSong()) || (b instanceof GradeBar gb && !gb.existsAllSongs())) {
					remove.add(b);
				}
			}
			l.removeAll(remove, true);
		}

		// Visibility is unconditional; MODE/difficulty fallback must never restore hidden charts.
		if (!showInvisibleCharts) {
			for (int i = l.size - 1; i >= 0; i--) {
				if (l.get(i) instanceof SongBar song && song.getSongData() != null && (song.getSongData().getSongReview().getFavorite()
						& (SongData.INVISIBLE_SONG | SongData.INVISIBLE_CHART)) != 0) l.removeIndex(i);
			}
		}

		if (l.size > 0) {
			final PlayerConfig config = select.resource.getPlayerConfig();
			int modeIndex = 0;
			for(;modeIndex < MusicSelector.MODE.length && MusicSelector.MODE[modeIndex] != config.getModeFilter();modeIndex++);
			int difficultyIndex = 0;
			for(;difficultyIndex < MusicSelector.DIFFICULTY.length && MusicSelector.DIFFICULTY[difficultyIndex] != config.getDifficultyFilter();difficultyIndex++);
			boolean filtered = false;
			boolean songInformationLoaded = false;
			for(int difficultyTrialCount = 0; difficultyTrialCount < MusicSelector.DIFFICULTY.length && !filtered; difficultyTrialCount++, difficultyIndex++) {
				final DifficultyFilter difficulty = MusicSelector.DIFFICULTY[difficultyIndex % MusicSelector.DIFFICULTY.length];
				if (difficulty.requiresSongInformation() && !songInformationLoaded) {
					loadSongInformation(l);
					songInformationLoaded = true;
				}
				for(int modeTrialCount = 0, trialModeIndex = modeIndex; modeTrialCount < MusicSelector.MODE.length; modeTrialCount++, trialModeIndex++) {
					final ModeFilter mode = MusicSelector.MODE[trialModeIndex % MusicSelector.MODE.length];
					if (!config.isModeFilterEnabled(mode)) {
						continue;
					}
					Array<Bar> remove = new Array<Bar>();
					for (Bar b : l) {
						if(b instanceof SongBar sb && sb.getSongData() != null) {
							final SongData song = sb.getSongData();
							if(!mode.matches(song.getMode())
									|| !difficulty.matches(song)) {
								remove.add(b);
							}
						}
					}
					if(l.size != remove.size) {
						config.setModeFilter(mode);
						config.setDifficultyFilter(difficulty);
						l.removeAll(remove, true);
						filtered = true;
						break;
					}
				}
			}

			if (bar != null) {
				dir.addLast(bar);
				if (dir.size > prevdirsize) {
					sourcebars.addLast(prevbar);
				}
			}

			Bar[] newcurrentsongs = l.toArray(Bar.class);
			for (Bar b : newcurrentsongs) {
				if (b instanceof SongBar sb) {
					SongData sd = sb.getSongData();
					if (sd != null && select.getScoreDataCache().existsScoreDataCache(sd, config.getLnmode())) {
						b.setScore(select.getScoreDataCache().readScoreData(sd, config.getLnmode()));
					}
				}
			}

			if(isSortable) {
				final BarSorter sorter = BarSorter.valueOf(select.main.getPlayerConfig().getSortid());
			    sort(newcurrentsongs, sorter != null ? sorter : BarSorter.TITLE);
			}

			Array<Bar> bars = new Array<Bar>();
			if (select.main.getPlayerConfig().isRandomSelect()) {
				try {
					SongData[] baseTargets = Stream.of(newcurrentsongs)
							.filter(songBar -> songBar instanceof SongBar sb && sb.getSongData() != null && sb.getSongData().getPath() != null)
							.map(songBar -> ((SongBar) songBar).getSongData()).toArray(SongData[]::new);
					boolean scoresWarmed = false;
					for (RandomFolder randomFolder : randomFolderList) {
						SongData[] randomTargets = baseTargets;
						if (randomFolder.getFilter() != null) {
							if (!scoresWarmed && baseTargets.length > 0) {
								select.getScoreDataCache().readScoreDatas((s, sc) -> {}, baseTargets, config.getLnmode());
								scoresWarmed = true;
							}
							randomTargets = Stream.of(baseTargets).
									filter(r -> randomFolder.filter(select.getScoreDataCache().readScoreData(r, config.getLnmode()))).toArray(SongData[]::new);
						}
						if ((randomFolder.getFilter() != null && randomTargets.length >= 1)
								|| (randomFolder.getFilter() == null && randomTargets.length >= 2)) {
							Bar randomBar = new ExecutableBar(randomTargets, select.main.getCurrentState(),
									randomFolder.getName());
							bars.add(randomBar);
						}
					}
				} catch (Throwable e) {
					e.printStackTrace();
				}
			}

			bars.addAll(newcurrentsongs);

			currentsongs = bars.toArray(Bar.class);
			
			select.getBarRender().updateBarText();

			selectedindex = 0;

			// 変更前と同じバーがあればカーソル位置を保持する
			if (sourcebar != null) {
				prevbar = sourcebar;
			}
			if (prevbar != null) {
				if (prevbar instanceof SongBar prevsong && prevsong.existsSong()) {
					for (int i = 0; i < currentsongs.length; i++) {
						if (currentsongs[i] instanceof SongBar sb && sb.existsSong() && sb.getSongData().getSha256().equals(prevsong.getSongData().getSha256())) {
							selectedindex = i;
							break;
						}
					}
				} else {
					for (int i = 0; i < currentsongs.length; i++) {
						if (currentsongs[i].getClass() == prevbar.getClass() && currentsongs[i].getTitle().equals(prevbar.getTitle())) {
							selectedindex = i;
							break;
						}
					}

				}
			}

			if (!disposed && !suspended) {
				loader = new BarContentsLoaderThread(select, currentsongs);
				loader.start();
			}
			select.getScoreDataProperty().update(currentsongs[selectedindex].getScore(),
					currentsongs[selectedindex].getRivalScore());

			StringBuilder str = new StringBuilder();
			for (Bar b : dir) {
				str.append(b.getTitle()).append(" > ");
			}
			dirString = str.toString();

			select.selectedBarMoved();

			return true;
		}

		if (dir.size > 0) {
			updateBar(dir.last());
		} else {
			updateBar(null);
		}
		Logger.getGlobal().warning("楽曲がありません");
		return false;
	}

	static void sort(Bar[] bars, BarSorter sorter) {
		sort(bars, BarComparators.of(sorter));
	}

	/**
	 * 並べ替える。読み込みスレッドがスコアを途中で入れると順序が矛盾し、例外になることがある。そのときは元の順のままにする。
	 * The loader thread may publish scores during the sort, which makes the order inconsistent; the bars then keep their order.
	 */
	static void sort(Bar[] bars, Comparator<? super Bar> comparator) {
		final Bar[] sorted = bars.clone();
		try {
			Arrays.sort(sorted, comparator);
		} catch (RuntimeException e) {
			Logger.getGlobal().warning("選曲バーを並べ替えられませんでした : " + e);
			return;
		}
		System.arraycopy(sorted, 0, bars, 0, bars.length);
	}

	/**
	 * 表示するバーを直接設定する(スキンプレビューのデモ画面用)。楽曲 DB・スコアは読まない
	 *
	 * @param parent 開いているフォルダ(null ならルート)
	 * @param bars 表示するバー
	 * @param selected 選択中のバーのインデックス
	 */
	public void setBars(DirectoryBar parent, Bar[] bars, int selected) {
		stopLoader();
		dir.clear();
		sourcebars.clear();
		if (parent != null) {
			dir.addLast(parent);
		}
		dirString = parent != null ? parent.getTitle() + " > " : "";
		currentsongs = bars;
		selectedindex = selected;
		select.getBarRender().updateBarText();
		select.getScoreDataProperty().update(currentsongs[selectedindex].getScore(),
				currentsongs[selectedindex].getRivalScore());
	}

	private void loadSongInformation(Array<Bar> bars) {
		SongInformationAccessor informationAccessor = select.main.getInfoDatabase();
		if (informationAccessor == null) {
			return;
		}
		SongData[] songs = Stream.of(bars.toArray(Bar.class))
				.filter(bar -> bar instanceof SongBar)
				.map(bar -> ((SongBar) bar).getSongData())
				.filter(Objects::nonNull)
				.toArray(SongData[]::new);
		informationAccessor.getInformation(songs);
	}

	public void close() {
		if(dir.size == 0) {
			select.executeEvent(EventType.sort);
			return;
		}

		final DirectoryBar current = dir.removeLast();
		final DirectoryBar parent = dir.size > 0 ? dir.last() : null;
		dir.addLast(current);
		updateBar(parent);
		select.play(FOLDER_CLOSE);
	}

	public Queue<DirectoryBar> getDirectory() {
		return dir;
	}

	public String getDirectoryString() {
		return dirString;
	}

	/** The bars on screen. Another folder has another array. */
	public Object getBars() { return currentsongs; }
	public int getBarCount() { return currentsongs == null ? 0 : currentsongs.length; }
	public int getSelectedIndex() { return selectedindex; }
	public Bar getBarAt(int index) {
		return index >= 0 && index < getBarCount() ? currentsongs[index] : null;
	}

	public Bar getSelected() {
		return currentsongs != null && selectedindex >= 0 && selectedindex < currentsongs.length
				? currentsongs[selectedindex] : null;
	}

	public void setSelected(Bar bar) {
		for (int i = 0; i < currentsongs.length; i++) {
			if (currentsongs[i].getTitle().equals(bar.getTitle())) {
				selectedindex = i;
				select.getScoreDataProperty().update(currentsongs[selectedindex].getScore(),
						currentsongs[selectedindex].getRivalScore());
				break;
			}
		}
	}

	public float getSelectedPosition() {
		return currentsongs != null && currentsongs.length > 0 ? ((float) selectedindex) / currentsongs.length : 0;
	}

	/** Move the cursor to an item of the current list; the caller reports the change. */
	public void setSelectedIndex(int index) {
		if (getBarAt(index) == null) return;
		selectedindex = index;
		select.getScoreDataProperty().update(currentsongs[index].getScore(), currentsongs[index].getRivalScore());
	}

	public void setSelectedPosition(float value) {
		if (value >= 0 && value < 1) {
			selectedindex = (int) (currentsongs.length * value);
		}
		select.getScoreDataProperty().update(currentsongs[selectedindex].getScore(),
				currentsongs[selectedindex].getRivalScore());
	}

	public void move(boolean inclease) {
		if (inclease) {
			selectedindex++;
		} else {
			selectedindex += currentsongs.length - 1;
		}
		selectedindex = selectedindex % currentsongs.length;
		select.getScoreDataProperty().update(currentsongs[selectedindex].getScore(),
				currentsongs[selectedindex].getRivalScore());
	}

	private Bar createCommandBar(MusicSelector select, CommandFolder folder) {
		return (folder.getFolder() != null && folder.getFolder().length > 0 || folder.getRandomCourse() != null && folder.getRandomCourse().length > 0) ?
			new ContainerBar(folder.getName(), Stream.concat(
					Stream.of(folder.getFolder()).map(child -> createCommandBar(select, child))
					,Stream.of(folder.getRandomCourse()).map(RandomCourseBar::new)).toArray(Bar[]::new)) : 
			new CommandBar(select, folder.getName(), folder.getSql(), folder.isShowall());
	}

	public void addSearch(SearchWordBar bar) {
		for (SearchWordBar s : search) {
			if (s.getTitle().equals(bar.getTitle())) {
				search.removeValue(s, true);
				break;
			}
		}
		if (search.size >= select.resource.getConfig().getMaxSearchBarCount()) {
			search.removeIndex(0);
		}
		search.add(bar);
	}

	public void addRandomCourse(GradeBar bar, String dirString) {
		if (randomCourseResult.size >= 100) {
			randomCourseResult.removeIndex(0);
		}
		randomCourseResult.add(new RandomCourseResult(bar, dirString));
	}

	synchronized public void setAppendDirectoryBar(String key, Bar bar) {
	    this.appendFolders.put(key, bar);
	}

	public static final class CommandFolder {

		private String name;
		private CommandFolder[] folder = new CommandFolder[0];
		private String sql;
		private RandomCourseData[] rcourse = RandomCourseData.EMPTY;
		private boolean showall = false;

		public String getName() {
			return name;
		}

		public void setName(String name) {
			this.name = name;
		}

		public CommandFolder[] getFolder() {
			return folder;
		}

		public void setFolder(CommandFolder[] songs) {
			this.folder = songs;
		}

		public String getSql() {
			return sql;
		}

		public void setSql(String sql) {
			this.sql = sql;
		}

		public RandomCourseData[] getRandomCourse() { return rcourse; }

		public void setRandomCourse(RandomCourseData[] course) { this.rcourse = course; }

		public boolean isShowall() {
			return showall;
		}

		public void setShowall(boolean showall) {
			this.showall = showall;
		}
	}

	private record RandomCourseResult(GradeBar course, String dirString) {
	}

	/**
	 * 選曲バー内のスコアデータ等を読み込むためのスレッド
	 */
	static final class BarContentsLoaderThread extends Thread {

		private final MusicSelector select;
		/**
		 * データ読み込み対象の選曲バー
		 */
		private final Bar[] bars;
		/**
		 * 読み込み終了フラグ
		 */
		private volatile boolean stop = false;
		/** 読み込み中にライバルを変えられても、名前とスコアの組を保つ。 / Taken together: the rival may change while loading. */
		private final ScoreDataCache rival;
		private final String rivalName;

		public BarContentsLoaderThread(MusicSelector select, Bar[] bar) {
			super("selection-bar-loader");
			this.select = select;
			this.bars = bar;
			this.rival = select.getRivalScoreDataCache();
			this.rivalName = rival != null ? select.getRival().getName() : null;
		}

		@Override
		public void run() {
			if (stop) return;
			final GameContext main = select.main;
			final PlayerConfig config = select.resource.getPlayerConfig();

			List<SongData> songs = new ArrayList<>();
			// loading score
			// TODO collectorを使用してスコアをまとめて取得
			for (Bar bar : bars) {
				if (stop) return;
				try {
					if (bar instanceof SongBar sb && sb.existsSong()) {
						SongData sd = sb.getSongData();
						songs.add(sd);
						if (bar.getScore() == null) {
							bar.setScore(select.getScoreDataCache().readScoreData(sd, config.getLnmode()));
						}
						if (stop) return;
						boolean compatible = !(select.getScoreDataCache() instanceof PrimaryScoreDataCache cache)
								|| cache.usesStandardRule(sd, config.getLnmode());
						if (!compatible) bar.setRivalScore(null);
						if (!stop && compatible && rival != null && bar.getRivalScore() == null) {
							final ScoreData rivalScore = rival.readScoreData(sd, config.getLnmode());
							if(rivalScore != null) {
								rivalScore.setPlayer(rivalName);							
							}
							bar.setRivalScore(rivalScore);
						}
						for (int i = 0; !stop && i < MusicSelector.REPLAY; i++) {
							sb.setExistsReplay(i, main.getPlayDataAccessor().existsReplayData(sd.getSha256(), sd.hasUndefinedLongNote(),config.getLnmode(), i));						
						}
					} else if (bar instanceof GradeBar gb && gb.existsAllSongs()) {
						String[] hash = new String[gb.getSongDatas().length];
						boolean ln = false;
						for (int j = 0; j < gb.getSongDatas().length; j++) {
							hash[j] = gb.getSongDatas()[j].getSha256();
							ln |= gb.getSongDatas()[j].hasUndefinedLongNote();
						}
						CourseDataConstraint[] constraint = gb.getCourseData().getConstraint();
						final SecondaryScoringRule rule = select.getScoreDataCache() instanceof PrimaryScoreDataCache cache
								? cache.courseRule(gb.getCourseData()) : SecondaryScoringRule.BEATORAJA;
						final boolean standard = rule == SecondaryScoringRule.BEATORAJA;
						// ほかの判定方式のコースは LN に固定してプレイする / Courses of another rule are always played as LN
						final int lnmode = standard ? CourseDataConstraint.lnMode(constraint, config.getLnmode()) : 0;
						final ScoreData[] scores = new ScoreData[3];
						for (int option = 0; option < scores.length; option++) {
							scores[option] = standard ? main.getPlayDataAccessor().readScoreData(hash, ln, lnmode, option, constraint)
									: main.getPlayDataAccessor().readRuleCourseBest(rule, hash, option, constraint);
							if (stop) return;
						}
						gb.setScore(scores[0]);
						gb.setMirrorScore(scores[1]);
						gb.setRandomScore(scores[2]);
						for (int i = 0; !stop && i < MusicSelector.REPLAY; i++) {
							gb.setExistsReplay(i, main.getPlayDataAccessor().existsReplayData(hash, ln, lnmode, i, constraint));						
						}
					}

					if (!stop && select.resource.getConfig().isFolderlamp()) {
						if (bar instanceof DirectoryBar) {
							((DirectoryBar) bar).updateFolderStatus();
						}
					}
				} catch (RuntimeException e) {
					// 1 つのバーの失敗で、残りのスコアやバナーを読まないままにしない。 / One bar must not keep the others from loading.
					Logger.getGlobal().warning("選曲バーの情報を読み込めませんでした : " + e);
				}
			}
			if (stop) return;
			final SongInformationAccessor info = main.getInfoDatabase();
			if (info != null) {
				for (int start = 0; !stop && start < songs.size(); start += 512) {
					info.getInformation(songs.subList(start, Math.min(start + 512, songs.size())).toArray(SongData[]::new));
				}
			}
		}

		/**
		 * データ読み込みを中断する
		 */
		public void stopRunning() {
			stop = true;
			interrupt();
		}
	}
}
