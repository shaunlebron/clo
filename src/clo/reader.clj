(ns clo.reader
  "Read Clo source as data. No evaluation or user-defined reader macros."
  (:require [clojure.string :as str]))

(defrecord NativeString [prefix text])
(defn native-string? [x] (instance? NativeString x))

;; Preserve each token for emission. Dimensions and bounds also need its magnitude.
(defrecord NumericLiteral [text suffix magnitude])
(defn numeric-literal? [x] (instance? NumericLiteral x))
(defn integer-literal? [x] (and (numeric-literal? x) (some? (:magnitude x))))
(defn positive-integer? [x]
  (and (integer-literal? x) (pos? (:magnitude x)) (not (str/starts-with? (:text x) "-"))))

(defn fail [loc message]
  (throw (ex-info message loc)))

;; Only an attached name opens a generic. Leave <, <= and << as operators.
;; The last alternative catches stray characters at their origin.
(defn token-pattern [atom-pattern]
  (re-pattern (str #"\s+|,|;[^\r\n]*|[@L#]?\"(?:[^\"\\]++|\\.)*+\"|[@L#]?\""
                   #"|#\?@?\(|##?\(|#\*\*?|#&|#\[|(?<generic><)(?=[A-Za-z_])|[()\[\]{}^]|" atom-pattern "|.")))

;; Split adjacent closers in <A <B C>>. Inside ordinary lists, > remains
;; part of a symbol. Keep -> intact even in a generic method name.
(def normal-atom #"[^\s,;\"()\[\]{}^#]+")
(def normal-tokens (token-pattern normal-atom))
(def angle-tokens (token-pattern #"(?:->|[^\s,;\"()\[\]{}^#>])++"))

(defn scanner [source]
  (let [tokens (re-matcher normal-tokens source)
        row (volatile! 1)
        line-start (volatile! 0)]
    (fn next-token [& [mode pattern]]
      (.usePattern tokens (if (true? mode) angle-tokens (or pattern normal-tokens)))
      (loop [blanks 0]
        (when (.find tokens)
          (let [text (.group tokens)
                start (.start tokens)
                loc {:row @row :col (inc (- start @line-start))}]
            (when (or (str/includes? text "\n") (str/includes? text "\r"))
              (let [breaks (re-matcher #"\r\n?|\n" text)]
                (while (.find breaks)
                  (vswap! row inc)
                  (vreset! line-start (+ start (.end breaks))))))
            (if (or (re-find #"^[\s;]" text) (and (= text ",") (not= mode :commas)))
              (recur (+ blanks (max 0 (- @row (:row loc) 1))))
              [(if (and (= text "<") (.group tokens "generic")) :generic text)
               (assoc loc :end-row @row :end-col (inc (- (.end tokens) @line-start))) blanks])))))))

(defn string-value [text loc]
  (when (= text "\"") (fail loc "Unclosed string"))
  (str/replace (subs text 1 (dec (count text))) #"\\(u[0-9a-fA-F]{4}|.)"
    (fn [[_ escape]]
      (case escape
        "n" "\n" "t" "\t" "r" "\r" "\"" "\"" "\\" "\\"
        "(" (fail loc "Use (str ...) to combine strings and expressions")
        (if (= 5 (count escape))
          (str (char (Integer/parseInt (subs escape 1) 16)))
          (fail loc (str "Invalid string escape \\" escape)))))))

(defn integer-value [text]
  (when-let [[_ digits] (re-matches #"[+-]?(0[xX][0-9A-Fa-f]+|0[0-7]*|[1-9][0-9]*)" text)]
    (let [hex? (re-find #"^0[xX]" digits)
          radix (cond hex? 16 (str/starts-with? digits "0") 8 :else 10)]
      (->NumericLiteral text nil (BigInteger. (if hex? (subs digits 2) digits) radix)))))

(defn number-value [text loc]
  (or (integer-value text)
      (when (re-matches #"[+-]?\d+(?:\.\d*(?:[eE][+-]?\d+)?|[eE][+-]?\d+)" text)
        (when-not (Double/isFinite (parse-double text)) (fail loc "Double out of range"))
        (->NumericLiteral text "" nil))))

(defn atom-value [language reserved text loc]
  (case text
    ":" (if (:typed? language) :clo/type (fail loc "Unexpected standalone colon"))
    "|" (with-meta '| loc)
    ":-" (fail loc "Use : before a type")
    ":=" (fail loc "Use = before an initializer or default")
    ":->" (fail loc "Use -> before a result type")
    ":<>" :<>
    (cond
      (str/starts-with? text "\"") (string-value text loc)
      (re-find #"^[+-]?\.?\d" text)
      (let [handler (get-in language [:readers :number])
            value (if handler (handler language text loc) (number-value text loc))]
        (when-not value (fail loc (str "Invalid number " text)))
        (with-meta value loc))
      (re-matches #":[A-Za-z_>-][\w>-]*\??" text) (keyword (subs text 1))
      ;; Punctuation operators are available only in dialects with a handler.
      (and (#{"%" "~"} text) (get-in language [:expressions (symbol text)]))
      (with-meta (symbol text) loc)
      ;; A leading colon marks a keyword. Internal colons belong to the symbol.
      (or (re-matches #"[A-Za-z_.*+!<>=&?-][\w.*+!<>=&?-]*(?::{1,2}[A-Za-z_][\w.?!-]*)*(?:/[A-Za-z_][\w-]*)?" text)
          (= text "/")
          (when-let [pattern (get-in language [:readers :symbol-pattern])]
            (re-matches pattern text)))
      (let [x (symbol text)]
        (when-let [message (or (reserved x) (reserved (namespace x)))]
          (fail loc message))
        (if-let [handler (get-in language [:readers :symbol])]
          (handler language x loc)
          (with-meta x loc)))
      :else (if-let [read-token (get-in language [:readers :token])]
              (read-token text loc)
              (fail loc (str "Unexpected token " text))))))

(def closing {:generic ">" "#?(" ")" "#?@(" ")" "(" ")" "#(" ")" "##(" ")" "#[" "]" "[" "]" "{" "}"})

(defn read-extension [language open value loc]
  (if-let [handler (get-in language [:readers open])]
    (with-meta (handler language value loc) loc)
    (fail loc (str "Reader form " open " is unavailable in " (:id language)))))

;; Keep an annotation's place even when a substitution removes the next modifier.
;; Its payload is metadata, outside substitution walks.
(defrecord ModifierAnnotation [])
(defn modifier-annotation [x]
  (with-meta (->ModifierAnnotation) (assoc (meta x) ::annotation x)))
(defn modifier-annotation? [x] (instance? ModifierAnnotation x))

(defn after-pipe? [items & [grouped?]]
  (loop [[x & more] (rseq items)]
    (cond
      (= '| x) true
      (or (modifier-annotation? x)
          (and (simple-symbol? x) (not= '= x))
          (and grouped? (grouped? x))) (recur more)
      :else false)))

(defn declaration-annotations [payload items]
  (reduce (fn [out x]
            (if-let [a (payload x)]
              (do (when-not (after-pipe? out)
                    (fail (meta x) "Put declaration annotations after |"))
                  (conj out (modifier-annotation a)))
              (conj out x)))
          [] items))

(defn read-items [{:keys [readers]} items]
  (if-let [finish (:annotations readers)] (finish items) items))

;; Only the first separator selects a tuple. Later commas in calls are whitespace.
(defn tuple-or-call [items loc first-size]
  (let [comma? #(= ::comma %)]
    (cond
      (comma? (first items)) (fail loc "Expected a value before the comma")
      (comma? (get items first-size))
      (do
        (when (some #(every? comma? %) (partition 2 1 items))
          (fail loc "Missing tuple element"))
        (apply list 'tuple (remove comma? items)))
      :else (apply list (remove comma? items)))))

(defn collection-value [language open items loc]
  (case open
    ("#?(" "#?@(") items
    "(" (if-let [message (get-in language [:reader-head-errors (first items)])]
          (fail loc message)
          (if (get-in language [:readers open])
            (read-extension language open items loc)
            (with-meta (apply list items) loc)))
    "[" (let [read-vector (get-in language [:readers open])
              ;; Postfix attributes belong to their target before counting groups.
              items (if-let [attach (get-in language [:readers :vector-items])] (attach items) items)
              ;; Keep boundaries for declaration contexts without changing
              ;; the contents of literal vectors, patterns or array types.
              commas (when (:declaration language)
                       (keep-indexed #(when (= ::comma %2) %1) items))
              loc (if (seq commas)
                    (assoc loc ::commas (mapv - commas (range))) loc)
              items (if (and (seq commas) (not (get-in language [:readers :group-commas open])))
                      (vec (remove #{::comma} items)) items)]
          (if read-vector
            (vary-meta (read-vector language items loc) merge loc)
            (with-meta items loc)))
    "{" (if (get-in language [:readers open])
          (read-extension language open items loc)
          (do
            (when (odd? (count items)) (fail loc "Expected a value for each map key"))
            (let [result (apply array-map items)]
              (when-not (= (count items) (* 2 (count result))) (fail loc "Duplicate map key"))
              (with-meta result loc))))
    (read-extension language open items loc)))

(defn span [start end]
  (assoc start :end-row (:end-row end) :end-col (:end-col end)))

(defn- select-branch [output open items loc]
  (let [pairs (partition 2 items)
        keys (map first pairs)
        splice? (= open "#?@(")]
    (when-not (and (seq items) (even? (count items)) (every? keyword? keys)
                   (apply distinct? keys) (or (not splice?) (every? (comp vector? second) pairs)))
      (fail loc "Expected distinct output keywords paired with forms, or vectors for #?@"))
    (if-let [[_ body] (first (filter #(= output (first %)) pairs))]
      (if splice? body [body])
      [])))

;; Keep blank lines on the following form. Plain values like strings and
;; keywords cannot carry metadata, so retain their positions on the collection.
(defn- append-item [items x blanks]
  (cond
    (or (empty? items) (zero? blanks)) (conj items x)
    (meta x) (conj items (vary-meta x assoc ::blank-lines blanks))
    :else
    (let [i (count items)
          previous (peek items)]
      (cond-> (vary-meta (conj items x) assoc-in [::gaps i] blanks)
        (meta previous) (assoc (dec i) (vary-meta previous assoc ::after blanks))))))

(defn inherit-spacing [target prefix]
  (vary-meta target merge (select-keys (meta prefix) [::blank-lines])))

(defn with-reader [languages source aliases read-source]
  (let [scan (scanner source)
        pending (volatile! nil)
        ;; Internal symbols can only be introduced by their reader forms.
        reserved (into {} (mapcat :reader-errors (vals languages)))]
    (letfn [(language [kind] (or (languages kind) {:id kind}))
            ;; Split name: where type markers are legal, even on a metadata target.
            ;; Keep the name and the colon's source spans disjoint.
            (next-token [kind & [mode read-atom]]
              (if-let [token @pending]
                (do (vreset! pending nil) token)
                (when-let [[text loc blanks :as token] (scan mode (get-in (language kind) [:readers :tokens]))]
                  (if (and (string? text) (str/ends-with? text ":")
                           (not read-atom) (:typed? (language kind))
                           (re-matches #"[A-Za-z_][\w.?!-]*:" text))
                    (let [col (dec (:end-col loc))]
                      (vreset! pending [":" (assoc loc :col col) 0])
                      [(subs text 0 (dec (count text))) (assoc loc :end-col col) blanks])
                    token))))
            (form [kind [text loc] & [read-atom]]
              (cond
                (closing text) (group kind text loc)
                (contains? aliases text)
                (let [x (aliases text)]
                  (if (symbol? x) (with-meta x loc) x))
                (get-in (language kind) [:prefixes text])
                (let [token (next-token kind)]
                  (when-not token (fail loc (str "Expected a form after " text)))
                  (let [value (form kind token)
                        op (get-in (language kind) [:prefixes text])]
                    (when (str/starts-with? text "#")
                      (cond
                        (symbol? value)
                        (fail loc (str "Use " (subs text 1) value " for a name or member path"))
                        (and (::prefix (meta value)) (= op (first value)))
                        (fail loc "Keep repeated prefixes together on the name")))
                    (with-meta (list op value)
                      (span loc (or (meta value) (second token))))))
                (str/starts-with? text "#\"")
                (do
                  (when (= text "#\"") (fail loc "Unclosed regex literal"))
                  ;; The target owns regex escapes, including backslashes before quotes.
                  (read-extension (language kind) "#\"" (subs text 2 (dec (count text))) loc))
                (re-find #"^[@L]\"" text)
                (read-extension (language kind) (subs text 0 2) (string-value (subs text 1) loc) loc)
                (= text "^")
                (let [token (next-token kind)
                      annotation (when token (form kind token))
                      validate (:metadata (language kind))
                      attrs (if validate (validate annotation loc)
                                (fail loc (str "Metadata is unavailable in " kind)))
                      [name end :as target] (next-token kind)
                      accepts? (:metadata-target? (language kind))
                      x (when target
                          (if accepts? (form kind target)
                            (atom-value (language kind) reserved name end)))]
                  (when-not ((or accepts? simple-symbol?) x) (fail loc "Expected a name after metadata"))
                  (with-meta x (merge (meta x) (span loc (or (meta x) end)) attrs)))
                read-atom (read-atom text loc #(atom-value (language kind) reserved %1 %2))
                :else (atom-value (language kind) reserved text loc)))
            (append-form [kind items [text loc blanks :as token] read-atom]
              (cond
                (and (contains? aliases text) (nil? (aliases text))) items
                (#{"#?(" "#?@("} text)
                (let [selected (select-branch kind text (group kind text loc) loc)]
                  (if (seq selected)
                    (into (append-item items (first selected) blanks) (rest selected))
                    items))
                :else (append-item items (form kind token read-atom) blanks)))
            (group [kind open start & [splice?]]
              (let [close (closing open)
                    read-atom (get-in (language kind) [:readers :group-atoms open])
                    comma (or (get-in (language kind) [:readers :group-commas open])
                              (when (and (= open "[") (:declaration (language kind))) ::comma))
                    child-language (get-in (language kind) [:readers :child-language])
                    mode (if comma :commas (= open :generic))]
                (loop [items []]
                  ;; A branch value uses the dialect of its preceding output key.
                  (let [branch? (and (#{"#?(" "#?@("} open) (odd? (count items)))
                        child (if branch? (peek items) kind)
                        [text loc :as token] (next-token child mode read-atom)]
                    (cond
                      (nil? token) (fail start (str "Unclosed " (if (= open :generic) "<" open) ", expected " close))
                      (= text ",") (recur (conj items comma))
                      (= text close)
                      ;; Attach annotations in the enclosing declaration after branch selection.
                      (let [dialect (language kind)
                            defer? (and (get-in dialect [:readers :annotations])
                                        (or splice? (and (= open "#?(") (even? (count items))
                                                         (every? keyword? (take-nth 2 items)))))]
                        (collection-value dialect open (if defer? items (read-items dialect items))
                                          (merge (span start loc) (meta items))))
                      (and branch? (= open "#?@(") (= text "["))
                      (recur (conj items (group child text loc true)))
                      (#{")" "]" "}"} text) (fail loc (str "Expected " close ", got " text))
                      :else
                      (let [target (or (when child-language (child-language open items text)) child)]
                        (recur (append-form target items token (when (= kind target) read-atom)))))))))]
      (read-source next-token form append-form))))

(defn read-forms [languages source output & [aliases]]
  (with-reader languages source aliases
    (fn [next-token form append-form]
      (loop [forms []]
        (if-let [token (next-token output)]
          (if (= output ::header) [(form output token)] (recur (append-form output forms token nil)))
          (read-items (languages output) forms))))))
