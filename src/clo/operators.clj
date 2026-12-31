(ns clo.operators
  "Native callable operators declared as data in language guides."
  (:require [clojure.edn :as edn]
            [clo.spec :as spec]))

(defn check [ok message form]
  (when-not ok (throw (ex-info message {:form form}))))

(defn validate [table]
  (check (map? table) "Expected an operator map" table)
  (doseq [[head {:keys [token prefix infix associativity grouping signed-operands condition logical] :as options}] table]
    (check (and (string? head) (re-matches #"\S+" head)) "Expected a callable operator spelling" head)
    (check (and (map? options)
                (every? #{:token :prefix :infix :associativity :grouping :signed-operands :condition :logical} (keys options)))
           "Unknown operator options" options)
    (check (or prefix infix) "Expected a prefix or infix operator" options)
    (check (or (nil? prefix) (true? prefix)) "Prefix operators take one operand" options)
    (check (or (nil? infix) (= :chain infix) (and (integer? infix) (<= 2 infix)))
           "Expected an infix arity of at least two or :chain" options)
    (check (if (= :chain infix) (#{:left :right :comparison} associativity) (nil? associativity))
           "Associativity requires a chain operator" options)
    (check (or (nil? grouping) (and (= :chain infix) (= :left grouping) (= :left associativity)))
           "Left grouping requires a left-associative chain" options)
    (check (or (nil? signed-operands) (and (true? signed-operands) infix))
           "Signed operand grouping requires an infix operator" options)
    (check (or (nil? condition) (and (true? condition) infix))
           "Condition grouping requires an infix operator" options)
    (check (or (nil? logical) (and (= :not logical) prefix)
               (and (#{:and :or} logical) infix))
           "Logical roles require matching prefix or infix operators" options)
    (when token (check (string? token) "Expected a literal operator token" token))
    (when prefix
      (check (re-matches #"(?:[!#%&*+./:<=>?^|~-]+|[A-Za-z_]\w*)" (or token head))
             "Expected a single prefix operator token" (or token head)))
    (check (re-matches #"(?:[!#%&*+./:<=>?^|~-]+|[A-Za-z_]\w*(?: [A-Za-z_]\w*)*)" (or token head))
           "Expected a native operator token" (or token head)))
  (check (= (count table) (count (set (map (fn [[head options]] (:token options head)) table))))
         "Declare each native token once; use subs for aliases" table)
  table)

(defn read-table [file]
  (let [blocks (filter #(= "operators" (:role %)) (spec/blocks file))]
    (check (<= (count blocks) 1) (str file " Expected one operator block") nil)
    (when-let [{:keys [line text]} (first blocks)]
      (try
        (let [input (java.io.PushbackReader. (java.io.StringReader. text))
              table (edn/read {:eof ::end} input)]
          (check (= ::end (edn/read {:eof ::end} input)) "Expected one operator map" table)
          (validate table))
        (catch Exception e
          (throw (ex-info (str file ":" line " " (ex-message e)) (ex-data e) e)))))))

(defn fixity [{:keys [prefix infix]} n]
  (cond
    (and prefix (= 1 n)) :prefix
    (and infix (if (= :chain infix) (<= 2 n) (= infix n))) :infix))

(defn install
  ([language table] (install language table (constantly nil)))
  ([language table current-form]
    (if (nil? table)
      language
      (let [old (for [[head handler] (:expressions language) :when (:clo/operator (meta handler))] head)
            expressions (apply dissoc (:expressions language) old)
            prefix-call (expressions 'clo/prefix)
            infix-call (expressions 'clo/infix)]
        (check (or (empty? table) (and prefix-call infix-call)) "Operator declarations require expression emitters" (:id language))
        (assoc language :operators table
          :expressions
          (into expressions
            (for [[spelling {:keys [token] :as options}] table
                  :let [head (symbol spelling)]]
              (do
                (check (not (contains? expressions head)) "Operator conflicts with a grammar handler" head)
                [head (with-meta
                        (fn [& args]
                          (case (fixity options (count args))
                            :prefix (apply prefix-call (or token spelling) args)
                            :infix (apply infix-call (or token spelling) args)
                            (check false (str "Invalid operator " head " with " (count args) " operands")
                                   (or (current-form) (apply list head args)))))
                        {:clo/operator options})]))))))))
