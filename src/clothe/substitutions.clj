(ns clothe.substitutions
  "Inline substitution tables for #clothe modules."
  (:require [clothe.reader :as reader]
            [clojure.edn :as edn]
            [clojure.string :as str]
            [clojure.walk :as walk]
            [rewrite-clj.node :as node]
            [rewrite-clj.parser :as parser]))

(defn check [ok message form]
  (when-not ok (throw (ex-info message {:form form}))))

(def omitted (Object.))

;; EDN drops commas. Recover empty columns only in direct :subs values,
;; keeping the EDN reader's values for every occupied column.
(defn columns [row values]
  (loop [[item & more] (node/children row), values values, vacant? true, out []]
    (cond
      (nil? item) (cond-> out (and vacant? (seq out)) (conj omitted))
      (= :comma (node/tag item))
      (let [holes (- (count (node/string item)) (if vacant? 0 1))]
        (recur more values true (into out (repeat holes omitted))))
      (node/printable-only? item) (recur more values vacant? out)
      :else (recur more (next values) false (conj out (first values))))))

(defn map-entries [form]
  (let [m (if (= :namespaced-map (node/tag form)) (last (node/children form)) form)]
    (partition 2 (remove node/printable-only? (node/children m)))))

(defn read-columns [config text]
  (if (and (map? (:subs config)) (str/includes? text ","))
    (let [header (first (remove node/printable-only? (node/children (parser/parse-string-all text))))
          rules (some (fn [[k v]] (when (= ":subs" (node/string k)) v)) (map-entries header))]
      (reduce (fn [config [key row]]
                (if (= :vector (node/tag row))
                  (update-in config [:subs (node/sexpr key)] #(columns row %))
                  config))
              config (map-entries rules)))
    config))

(defn header [source]
  (when-let [prefix (re-find #"\A(?:[\s,]++|;[^\r\n]*+)*+#clothe(?=[\s{]|$)" source)]
    (let [input (java.io.PushbackReader. (java.io.StringReader. (subs source (count prefix))))
          config (try (edn/read input)
                      (catch Exception e
                        (throw (ex-info (str "Invalid #clothe header: " (ex-message e)) {} e))))
          body (slurp input)]
      (check (and (map? config) (every? #{:langs :subs :globals :opts} (keys config)))
             "Expected #clothe with :langs and optional :subs, :globals and :opts" config)
      ;; Keep source locations in the body relative to the original file.
      (let [end (- (count source) (count body))]
        [(read-columns config (subs source (count prefix) end))
         (str (str/replace (subs source 0 end) #"[^\r\n]" " ") body)]))))

(defn rule-name [pattern]
  (if (list? pattern) (first pattern) pattern))

(defn check-rule [pattern replacements langs]
  (check (and (vector? replacements) (= (count langs) (count replacements)))
         (str "Expected one substitution per language for " pattern) replacements)
  (cond
    (qualified-keyword? pattern)
    (check (every? #(or (= omitted %) (simple-keyword? %)) replacements)
           "Expected a keyword or an empty column. Use a comma to omit a modifier." pattern)

    (symbol? pattern)
    (check (every? #(or (= omitted %) (nil? %) (symbol? %)) replacements)
           "Expected a symbol, nil or an empty column" pattern)

    (and (list? pattern) (qualified-symbol? (first pattern)))
    (let [args (rest pattern)]
      (check (and (every? simple-symbol? args) (= (count args) (count (set args))))
             "Expected distinct parameter names" pattern)
      (doseq [template replacements]
        (check (or (and (empty? args) (or (nil? template) (= omitted template)))
                   (and (list? template) (symbol? (first template))
                        (= args (filter (set args) (tree-seq coll? seq template)))))
               "Expected a call using each parameter once in order" template)))

    :else (check false "Expected a symbol, a qualified keyword or a call with a qualified head" pattern)))

(defn tables [langs rules]
  (check (map? rules) "Expected :subs to map names or calls to vectors" rules)
  (doseq [[pattern values] rules] (check-rule pattern values langs))
  (check (= (count rules) (count (set (map rule-name (keys rules)))))
         "Duplicate substitution name" rules)
  (into {} (for [[i lang] (map-indexed vector langs)]
             [lang (into {} (for [[pattern values] rules]
                              [(rule-name pattern) [pattern (nth values i)]]))])))

(defn aliases [rules]
  (into {} (for [[id [pattern value]] rules]
             [(str id) (if (keyword? pattern) (when-not (= omitted value) value) id)])))

(defn drop-omissions [form]
  (if (and (sequential? form) (some #(= omitted %) form))
    (let [items (remove #(= omitted %) form)
          ;; Vector comma offsets count retained items, including modifiers.
          loc (if-let [commas (::reader/commas (meta form))]
                (let [offsets (vec (reductions (fn [n x] (if (= omitted x) n (inc n))) 0 form))]
                  (assoc (meta form) ::reader/commas (mapv offsets commas)))
                (meta form))]
      (with-meta (if (vector? form) (vec items) (apply list items)) loc))
    form))

(defn expand [rules forms]
  (letfn [(rewrite [form]
            (when (seq? form)
              (check (not= omitted (first form)) "Cannot omit a call head" form))
            (let [x (drop-omissions form)]
              (cond
                (seq? x)
                (let [[pattern template] (rules (first x))]
                  (if (list? pattern)
                    (do (check (= (count x) (count pattern))
                               (str "Expected arguments for " pattern) x)
                        (if (list? template)
                          (with-meta (walk/postwalk-replace (zipmap (rest pattern) (rest x)) template)
                            (meta x))
                          template))
                    x))

                (symbol? x)
                (let [[pattern value] (rules x)]
                  (if (symbol? pattern)
                    (if (symbol? value) (with-meta value (meta x)) value)
                    x))

                :else x)))]
    (walk/postwalk rewrite forms)))
