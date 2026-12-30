(ns clo.objcpp
  (:require [clo.cpp :as cpp]
            [clo.objc :as objc]))

(def dialect (assoc (objc/with-objc cpp/dialect 'objc/block) :id :mm))

dialect
